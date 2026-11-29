// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.
package org.apache.cloudstack.halopsa.provisioning.exec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.inject.Inject;

import org.apache.cloudstack.acl.Role;
import org.apache.cloudstack.acl.RoleService;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.api.ApiServerService;
import org.apache.cloudstack.api.ApiServerService.AsyncCmdResult;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.command.user.network.CreateNetworkCmd;
import org.apache.cloudstack.api.command.user.vm.DeployVMCmd;
import org.apache.cloudstack.api.command.user.vm.DestroyVMCmd;
import org.apache.cloudstack.api.response.NetworkResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.jobs.AsyncJob;
import org.apache.cloudstack.framework.jobs.AsyncJobManager;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.provisioning.HaloProvisioningManagerImpl;
import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.api.ApiDispatcher;
import com.cloud.configuration.Resource.ResourceType;
import com.cloud.dc.DataCenter;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.Domain;
import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.service.ServiceOfferingVO;
import com.cloud.service.dao.ServiceOfferingDao;
import com.cloud.storage.DiskOfferingVO;
import com.cloud.storage.dao.DiskOfferingDao;
import com.cloud.user.Account;
import com.cloud.user.AccountService;
import com.cloud.user.AccountVO;
import com.cloud.user.DomainService;
import com.cloud.user.ResourceLimitService;
import com.cloud.user.User;
import com.cloud.user.UserAccount;
import com.cloud.user.dao.AccountDao;
import com.cloud.utils.component.ComponentContext;
import com.cloud.utils.exception.CloudRuntimeException;
import com.cloud.vm.UserVmVO;
import com.cloud.vm.dao.UserVmDao;
import com.cloud.vm.dao.VMInstanceDetailsDao;
import com.cloud.vm.VMInstanceDetailVO;
import com.cloud.network.NetworkService;

/**
 * {@link DeployGateway} on the management server. Reads use the DAOs where their API is stable and plain SQL on stable columns elsewhere; the pre-checks
 * are approximate by design (CloudStack's own checks run again inside the deploy job and its failure is read back). Creates go through the services
 * and through {@code ApiServerService.processAsyncCmd}, the same path as an API request, so the job runs under the owning account with its events.
 */
public class CloudStackDeployGateway implements DeployGateway {
    private static final Logger LOG = LogManager.getLogger(CloudStackDeployGateway.class);
    public static final String ORDER_KEY_DETAIL = "halo.order.key";
    private static final Pattern ERROR_TEXT = Pattern.compile("\"errortext\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    @Inject
    private DomainDao domainDao;
    @Inject
    private DomainService domainService;
    @Inject
    private AccountDao accountDao;
    @Inject
    private AccountService accountService;
    @Inject
    private RoleService roleService;
    @Inject
    private ResourceLimitService resourceLimitService;
    @Inject
    private DataCenterDao dataCenterDao;
    @Inject
    private ServiceOfferingDao serviceOfferingDao;
    @Inject
    private DiskOfferingDao diskOfferingDao;
    @Inject
    private UserVmDao userVmDao;
    @Inject
    private VMInstanceDetailsDao vmDetailsDao;
    @Inject
    private AsyncJobManager asyncJobManager;
    @Inject
    private ApiServerService apiServerService;
    @Inject
    private ApiDispatcher apiDispatcher;

    private static String accountRoleName() {
        return HaloProvisioningManagerImpl.AccountRole.value();
    }

    private static int capacityThresholdPercent() {
        return HaloProvisioningManagerImpl.CapacityThreshold.value();
    }

    // ------------------------------------------------------------------ lookups

    private static DomainInfo info(DomainVO d) {
        DomainInfo i = new DomainInfo();
        i.id = d.getId();
        i.uuid = d.getUuid();
        i.name = d.getName();
        i.path = d.getPath();
        return i;
    }

    private static AccountInfo info(Account a) {
        AccountInfo i = new AccountInfo();
        i.id = a.getId();
        i.uuid = a.getUuid();
        i.name = a.getAccountName();
        i.domainId = a.getDomainId();
        return i;
    }

    @Override
    public long rootDomainId() {
        return Domain.ROOT_DOMAIN;
    }

    @Override
    public Optional<DomainInfo> domainByUuid(String uuid) {
        DomainVO d = uuid == null ? null : domainDao.findByUuid(uuid);
        return d == null ? Optional.empty() : Optional.of(info(d));
    }

    @Override
    public Optional<DomainInfo> domainById(long id) {
        DomainVO d = domainDao.findById(id);
        return d == null ? Optional.empty() : Optional.of(info(d));
    }

    @Override
    public Optional<DomainInfo> findDomain(String name, Long parentDomainId) {
        DomainVO parent = domainDao.findById(parentDomainId == null ? Domain.ROOT_DOMAIN : parentDomainId);
        if (parent == null) {
            return Optional.empty();
        }
        DomainVO d = domainDao.findDomainByPath(parent.getPath() + name + "/");
        return d == null ? Optional.empty() : Optional.of(info(d));
    }

    @Override
    public Optional<AccountInfo> accountByUuid(String uuid) {
        Account a = uuid == null ? null : accountService.getAccountByUuid(uuid);
        return a == null ? Optional.empty() : Optional.of(info(a));
    }

    @Override
    public Optional<AccountInfo> findAccount(String name, long domainId) {
        Account a = accountDao.findActiveAccount(name, domainId);
        return a == null ? Optional.empty() : Optional.of(info(a));
    }

    @Override
    public List<AccountInfo> accountsInDomain(long domainId) {
        List<AccountInfo> out = new ArrayList<>();
        for (AccountVO a : accountDao.findActiveAccountsForDomain(domainId)) {
            if (a.getType() != Account.Type.PROJECT) {
                out.add(info(a));
            }
        }
        return out;
    }

    private String domainPath(Long domainId) {
        DomainVO d = domainDao.findById(domainId == null ? Domain.ROOT_DOMAIN : domainId);
        return d == null ? "/" : d.getPath();
    }

    @Override
    public Optional<String> resolveTemplate(String nameOrUuid, Long domainId, String zoneUuid) {
        // usable when public or featured, or (for a customer that has a domain) owned by an account in that domain's tree
        String owned = domainId == null ? "" : "OR account_id IN (SELECT a.id FROM cloud.account a JOIN cloud.domain d ON d.id = a.domain_id WHERE a.removed IS NULL AND d.path LIKE CONCAT(?, '%')) ";
        Object[] args = domainId == null ? new Object[] {nameOrUuid, nameOrUuid} : new Object[] {nameOrUuid, nameOrUuid, domainPath(domainId)};
        List<Row> rows = HaloDb.query("SELECT uuid FROM cloud.vm_template WHERE removed IS NULL AND state = 'Active' AND format <> 'ISO' AND (uuid = ? OR name = ?) "
                + "AND (`public` = 1 OR featured = 1 " + owned + ") ORDER BY id DESC LIMIT 1", args);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0).str("uuid"));
    }

    @Override
    public Optional<String> resolveDiskOffering(String nameOrUuid) {
        List<Row> rows = HaloDb.query("SELECT uuid FROM cloud.disk_offering WHERE removed IS NULL AND state = 'Active' AND compute_only = 0 AND (uuid = ? OR name = ?) LIMIT 1", nameOrUuid, nameOrUuid);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0).str("uuid"));
    }

    private Long zoneId(String zoneUuid) {
        DataCenterVO z = zoneUuid == null ? null : dataCenterDao.findByUuid(zoneUuid);
        return z == null ? null : z.getId();
    }

    @Override
    public Optional<String> resolveNetwork(String nameOrUuid, Owner owner, String zoneUuid) {
        List<Row> rows = HaloDb.query("SELECT uuid FROM cloud.networks WHERE removed IS NULL AND state IN ('Allocated', 'Implemented', 'Setup') AND data_center_id = ? AND (uuid = ? OR name = ?) "
                + "AND (account_id = ? OR guest_type = 'Shared') ORDER BY (account_id = ?) DESC LIMIT 1", zoneId(zoneUuid), nameOrUuid, nameOrUuid, owner.accountId == null ? -1L : owner.accountId, owner.accountId == null ? -1L : owner.accountId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0).str("uuid"));
    }

    @Override
    public Optional<NetworkInfo> defaultNetwork(Owner owner, String zoneUuid) {
        if (owner.accountId == null) {
            return Optional.empty();
        }
        List<Row> rows = HaloDb.query("SELECT id, uuid, name, account_id FROM cloud.networks WHERE removed IS NULL AND state IN ('Allocated', 'Implemented', 'Setup') AND data_center_id = ? AND account_id = ? AND traffic_type = 'Guest'",
                zoneId(zoneUuid), owner.accountId);
        if (rows.size() != 1) {
            return Optional.empty();
        }
        return Optional.of(network(rows.get(0)));
    }

    private static NetworkInfo network(Row r) {
        NetworkInfo n = new NetworkInfo();
        n.id = r.lng("id", 0);
        n.uuid = r.str("uuid");
        n.name = r.str("name");
        n.accountId = r.lng("account_id", 0);
        return n;
    }

    @Override
    public Optional<NetworkInfo> findNetwork(String name, long accountId) {
        List<Row> rows = HaloDb.query("SELECT id, uuid, name, account_id FROM cloud.networks WHERE removed IS NULL AND account_id = ? AND name = ? LIMIT 1", accountId, name);
        return rows.isEmpty() ? Optional.empty() : Optional.of(network(rows.get(0)));
    }

    @Override
    public OfferingInfo serviceOffering(String uuid) {
        ServiceOfferingVO so = uuid == null ? null : serviceOfferingDao.findByUuid(uuid);
        if (so == null) {
            return null;
        }
        OfferingInfo o = new OfferingInfo();
        o.uuid = so.getUuid();
        o.name = so.getName();
        o.custom = so.isDynamic();
        o.cpu = so.getCpu() == null ? 0 : so.getCpu();
        o.ramMb = so.getRamSize() == null ? 0 : so.getRamSize();
        return o;
    }

    // ------------------------------------------------------------------ validation

    private String zoneProblem(String zoneUuid) {
        DataCenterVO z = zoneUuid == null ? null : dataCenterDao.findByUuid(zoneUuid);
        if (z == null) {
            return "zone " + zoneUuid + " does not exist";
        }
        if (z.getAllocationState() != DataCenter.AllocationState.Enabled) {
            return "zone " + z.getName() + " is " + z.getAllocationState() + ", not Enabled";
        }
        return null;
    }

    @Override
    public List<String> validateCatalog(CatalogItem item) {
        List<String> p = new ArrayList<>();
        if (item.zoneUuid != null && dataCenterDao.findByUuid(item.zoneUuid) == null) {
            p.add("zone " + item.zoneUuid + " does not exist");
        }
        if (item.serviceOfferingUuid != null && serviceOfferingDao.findByUuid(item.serviceOfferingUuid) == null) {
            p.add("service offering " + item.serviceOfferingUuid + " does not exist");
        }
        if (item.diskOfferingUuid != null && !resolveDiskOffering(item.diskOfferingUuid).isPresent()) {
            p.add("disk offering " + item.diskOfferingUuid + " does not exist");
        }
        if (item.templateUuid != null && !resolveTemplate(item.templateUuid, null, item.zoneUuid).isPresent()) {
            p.add("template " + item.templateUuid + " does not exist or is not public");
        }
        if (item.networkOfferingUuid != null && HaloDb.queryOne("SELECT id FROM cloud.network_offerings WHERE uuid = ? AND removed IS NULL", item.networkOfferingUuid) == null) {
            p.add("network offering " + item.networkOfferingUuid + " does not exist");
        }
        if (CatalogItem.VM.equals(item.kind) && (item.zoneUuid == null || item.serviceOfferingUuid == null)) {
            p.add("a vm item needs a zone and a service offering");
        }
        if (CatalogItem.NETWORK.equals(item.kind) && (item.zoneUuid == null || item.networkOfferingUuid == null)) {
            p.add("a network item needs a zone and a network offering");
        }
        return p;
    }

    @Override
    public List<String> validateVm(Owner owner, VmSpec s) {
        List<String> p = new ArrayList<>();
        String z = zoneProblem(s.zoneUuid);
        if (z != null) {
            p.add(z);
        }
        if (owner.accountId != null) {
            List<Row> dup = HaloDb.query("SELECT id FROM cloud.vm_instance WHERE removed IS NULL AND account_id = ? AND type = 'User' AND (host_name = ? OR display_name = ?) AND state NOT IN ('Expunging', 'Destroyed') LIMIT 1", owner.accountId, s.name, s.name);
            if (!dup.isEmpty()) {
                p.add("a VM named " + s.name + " already exists in the account");
            }
        }
        if (s.ip != null) {
            List<Row> used = HaloDb.query("SELECT id FROM cloud.nics WHERE removed IS NULL AND ip4_address = ? AND state <> 'Deallocating' LIMIT 1", s.ip);
            if (!used.isEmpty()) {
                p.add("IP " + s.ip + " is already in use");
            }
        }
        return p;
    }

    @Override
    public List<String> validateNetwork(Owner owner, NetSpec s) {
        List<String> p = new ArrayList<>();
        String z = zoneProblem(s.zoneUuid);
        if (z != null) {
            p.add(z);
        }
        if (owner.accountId != null && findNetwork(s.name, owner.accountId).isPresent()) {
            p.add("a network named " + s.name + " already exists in the account");
        }
        return p;
    }

    @Override
    public List<String> validateHeadroom(Owner owner, Totals t, String zoneUuid) {
        List<String> p = new ArrayList<>();
        if (owner.accountId != null) {
            Account a = accountService.getAccount(owner.accountId);
            if (a != null) {
                need(p, a, ResourceType.user_vm, t.instances, "instances");
                need(p, a, ResourceType.cpu, t.cpu, "vCPU");
                need(p, a, ResourceType.memory, t.ramMb, "memory MB");
                need(p, a, ResourceType.primary_storage, t.storageGb * ResourceType.bytesToGiB, "primary storage (bytes)");
                need(p, a, ResourceType.network, t.networks, "networks");
            }
        }
        Long zid = zoneId(zoneUuid);
        if (zid != null && t.ramMb > 0) {
            Row r = HaloDb.queryOne("SELECT SUM(used_capacity) AS used, SUM(reserved_capacity) AS reserved, SUM(total_capacity) AS total FROM cloud.op_host_capacity WHERE data_center_id = ? AND capacity_type = 0", zid);
            if (r != null && r.get("total") != null && ((Number) r.get("total")).doubleValue() > 0) {
                double total = ((Number) r.get("total")).doubleValue();
                double used = (r.get("used") == null ? 0 : ((Number) r.get("used")).doubleValue()) + (r.get("reserved") == null ? 0 : ((Number) r.get("reserved")).doubleValue());
                double after = (used + t.ramMb * 1024.0 * 1024.0) * 100.0 / total;
                if (after > capacityThresholdPercent()) {
                    p.add(String.format("zone memory would reach %.0f%% (threshold %d%%)", after, capacityThresholdPercent()));
                }
            }
        }
        return p;
    }

    private void need(List<String> problems, Account a, ResourceType type, long want, String label) {
        if (want <= 0) {
            return;
        }
        long limit = resourceLimitService.findCorrectResourceLimitForAccount(a, type, null);
        if (limit < 0) {
            return;
        }
        long have = resourceLimitService.getResourceCount(a, type, null);
        if (have + want > limit) {
            problems.add("account " + a.getAccountName() + " has " + have + " of " + limit + " " + label + " used; the order needs " + want + " more");
        }
    }

    // ------------------------------------------------------------------ execution

    @Override
    public DomainInfo createDomain(String name, Long parentDomainId) {
        Domain d = domainService.createDomain(name, parentDomainId == null ? Domain.ROOT_DOMAIN : parentDomainId, null, null);
        if (d == null) {
            throw new CloudRuntimeException("Austin Cloud did not create domain " + name);
        }
        DomainVO vo = domainDao.findById(d.getId());
        return info(vo);
    }

    @Override
    public AccountInfo createAccount(String name, long domainId) {
        List<Role> roles = roleService.findRolesByName(accountRoleName());
        if (roles == null || roles.isEmpty()) {
            throw new CloudRuntimeException("No role named '" + accountRoleName() + "' (halopsa.provisioning.account.role)");
        }
        Role role = roles.get(0);
        Account.Type type = RoleType.getAccountTypeByRole(role, null);
        // a service user nobody can log in as: the password is random and thrown away, an administrator sets a real login later
        String password = UUID.randomUUID().toString() + UUID.randomUUID();
        UserAccount ua = accountService.createUserAccount("halo-" + StringUtils.left(name, 40), password, "Halo", "Order", "noreply+" + name.toLowerCase() + "@halopsa.invalid", null, name, type, role.getId(), domainId, null, null,
                null, null, User.Source.UNKNOWN);
        if (ua == null) {
            throw new CloudRuntimeException("Austin Cloud did not create account " + name);
        }
        Account a = accountService.getActiveAccountByName(name, domainId);
        if (a == null) {
            throw new CloudRuntimeException("Account " + name + " was created but cannot be read back");
        }
        return info(a);
    }

    @Override
    public void setLimit(AccountInfo account, int resourceType, long max) {
        resourceLimitService.updateResourceLimit(account.id, account.domainId, resourceType, max, null);
    }

    private Optional<VmInfo> vm(UserVmVO v) {
        if (v == null) {
            return Optional.empty();
        }
        VmInfo i = new VmInfo();
        i.id = v.getId();
        i.uuid = v.getUuid();
        i.name = v.getHostName();
        i.state = v.getState() == null ? null : v.getState().toString();
        i.removed = v.getRemoved() != null;
        ServiceOfferingVO so = serviceOfferingDao.findByIdIncludingRemoved(v.getServiceOfferingId());
        if (so != null) {
            i.serviceOfferingUuid = so.getUuid();
            i.cpu = so.getCpu() == null ? 0 : so.getCpu();
            i.ramMb = so.getRamSize() == null ? 0 : so.getRamSize();
            if (so.isDynamic()) {
                VMInstanceDetailVO c = vmDetailsDao.findDetail(v.getId(), "cpuNumber");
                VMInstanceDetailVO m = vmDetailsDao.findDetail(v.getId(), "memory");
                i.cpu = c == null ? i.cpu : Integer.parseInt(c.getValue());
                i.ramMb = m == null ? i.ramMb : Integer.parseInt(m.getValue());
            }
        }
        return Optional.of(i);
    }

    @Override
    public Optional<VmInfo> findVmByOrderKey(String key) {
        VmInfo best = null;
        for (VMInstanceDetailVO d : vmDetailsDao.findDetails(ORDER_KEY_DETAIL, key, null)) {
            Optional<VmInfo> v = vm(userVmDao.findByIdIncludingRemoved(d.getResourceId()));
            if (v.isPresent() && (best == null || best.isGone() && !v.get().isGone() || best.isGone() == v.get().isGone() && v.get().id > best.id)) {
                best = v.get();
            }
        }
        return Optional.ofNullable(best);
    }

    @Override
    public Optional<VmInfo> vmByUuid(String uuid) {
        return vm(userVmDao.findByUuidIncludingRemoved(uuid));
    }

    private Submitted submit(BaseAsyncCmd cmd, Map<String, String> params) {
        CallContext ctx = CallContext.register(User.UID_SYSTEM, Account.ACCOUNT_ID_SYSTEM);
        try {
            ComponentContext.inject(cmd);
            cmd.configure();
            AsyncCmdResult r = apiServerService.processAsyncCmd(cmd, params, ctx, User.UID_SYSTEM, accountService.getSystemAccount());
            Submitted s = new Submitted();
            s.jobId = r.jobId;
            s.resultUuid = r.objectUuid;
            return s;
        } catch (CloudRuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new CloudRuntimeException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
        } finally {
            CallContext.unregister();
        }
    }

    private void owner(Map<String, String> params, Owner o) {
        params.put(ApiConstants.DOMAIN_ID, o.domainUuid);
        params.put(ApiConstants.ACCOUNT, o.accountName);
    }

    @Override
    public Submitted submitDeployVm(VmSpec s, Owner owner, VmInfo existing) {
        if (existing != null) {
            // an entity from a crash between "allocate" and "store the job id": starting it again would need a hand-built job, and creating a second one would
            // duplicate the VM, so stop and let an administrator remove it (retry then deploys afresh)
            LOG.warn("VM {} carries order key {} but was never started", existing.uuid, s.orderKey);
            throw new CloudRuntimeException("VM " + existing.uuid + " (" + existing.state + ") from an earlier attempt carries this order key and never started: expunge it, then retry the step");
        }
        Map<String, String> p = new HashMap<>();
        owner(p, owner);
        p.put(ApiConstants.NAME, s.name);
        p.put(ApiConstants.DISPLAY_NAME, s.name);
        p.put(ApiConstants.ZONE_ID, s.zoneUuid);
        p.put(ApiConstants.SERVICE_OFFERING_ID, s.serviceOfferingUuid);
        p.put(ApiConstants.TEMPLATE_ID, s.templateUuid);
        if (s.networkUuid != null) {
            p.put(ApiConstants.NETWORK_IDS, s.networkUuid);
        }
        if (s.ip != null) {
            p.put(ApiConstants.IP_ADDRESS, s.ip);
        }
        if (s.diskOfferingUuid != null) {
            p.put(ApiConstants.DISK_OFFERING_ID, s.diskOfferingUuid);
            DiskOfferingVO off = diskOfferingDao.findByUuid(s.diskOfferingUuid);
            if (s.diskGb != null && off != null && off.isCustomized()) {
                p.put(ApiConstants.SIZE, String.valueOf(s.diskGb));
            }
        }
        int i = 0;
        p.put("details[" + i + "]." + ORDER_KEY_DETAIL, s.orderKey);
        if (s.cpu != null) {
            p.put("details[" + ++i + "].cpuNumber", String.valueOf(s.cpu));
        }
        if (s.ramMb != null) {
            p.put("details[" + ++i + "].memory", String.valueOf(s.ramMb));
        }
        return submit(new DeployVMCmd(), p);
    }

    @Override
    public Submitted submitNetwork(NetSpec s, Owner owner) {
        Map<String, String> p = new HashMap<>();
        owner(p, owner);
        p.put(ApiConstants.NAME, s.name);
        p.put(ApiConstants.DISPLAY_TEXT, s.name);
        p.put(ApiConstants.ZONE_ID, s.zoneUuid);
        p.put(ApiConstants.NETWORK_OFFERING_ID, s.networkOfferingUuid);
        if (s.gateway != null) {
            p.put(ApiConstants.GATEWAY, s.gateway);
        }
        if (s.netmask != null) {
            p.put(ApiConstants.NETMASK, s.netmask);
        }
        CallContext.register(User.UID_SYSTEM, Account.ACCOUNT_ID_SYSTEM);
        try {
            // createNetwork is a synchronous command: it has finished when dispatch returns
            CreateNetworkCmd cmd = new CreateNetworkCmd();
            ComponentContext.inject(cmd);
            cmd.configure();
            apiDispatcher.dispatch(cmd, p, true);
            Object resp = cmd.getResponseObject();
            Submitted sub = new Submitted();
            sub.resultUuid = resp instanceof NetworkResponse ? ((NetworkResponse) resp).getId() : null;
            return sub;
        } catch (CloudRuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new CloudRuntimeException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
        } finally {
            CallContext.unregister();
        }
    }

    @Override
    public JobStatus jobStatus(long jobId) {
        AsyncJob j = asyncJobManager.getAsyncJob(jobId);
        if (j == null) {
            return new JobStatus(JobState.FAILED, "async job " + jobId + " no longer exists", null);
        }
        switch (j.getStatus()) {
            case SUCCEEDED:
                return new JobStatus(JobState.SUCCEEDED, null, null);
            case FAILED:
            case CANCELLED:
                String res = j.getResult();
                Matcher m = res == null ? null : ERROR_TEXT.matcher(res);
                return new JobStatus(JobState.FAILED, m != null && m.find() ? m.group(1) : StringUtils.abbreviate(res, 500), null);
            default:
                return new JobStatus(JobState.PENDING, null, null);
        }
    }

    @Override
    public Submitted submitDestroyVm(VmInfo vm) {
        Map<String, String> p = new HashMap<>();
        p.put(ApiConstants.ID, vm.uuid);
        p.put(ApiConstants.EXPUNGE, "false");
        return submit(new DestroyVMCmd(), p);
    }

    @Override
    public boolean deleteNetwork(String networkUuid) {
        Row r = HaloDb.queryOne("SELECT id FROM cloud.networks WHERE uuid = ? AND removed IS NULL", networkUuid);
        if (r == null) {
            return true;
        }
        Row inUse = HaloDb.queryOne("SELECT id FROM cloud.nics WHERE network_id = ? AND removed IS NULL AND instance_id IN (SELECT id FROM cloud.vm_instance WHERE removed IS NULL AND state NOT IN ('Expunging')) LIMIT 1", r.lng("id", 0));
        if (inUse != null) {
            return false;
        }
        CallContext.register(User.UID_SYSTEM, Account.ACCOUNT_ID_SYSTEM);
        try {
            return networkService.deleteNetwork(r.lng("id", 0), false);
        } catch (RuntimeException e) {
            LOG.warn("Could not delete network {}: {}", networkUuid, e.getMessage());
            return false;
        } finally {
            CallContext.unregister();
        }
    }

    @Inject
    private NetworkService networkService;
}
