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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import java.util.ArrayList;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSVO;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.CreateFileServerCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.ListFileServerHistoryCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.ListFileServerJobsCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.ListFileServersCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.command.UpdateFileServerCmd;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerEventResponse;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerJobResponse;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerResponse;
import org.apache.commons.lang3.StringUtils;

import com.cloud.dc.DataCenter;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.network.Network;
import com.cloud.network.dao.NetworkDao;
import com.cloud.network.dao.NetworkVO;
import com.cloud.offering.DiskOffering;
import com.cloud.offering.ServiceOffering;
import com.cloud.service.dao.ServiceOfferingDao;
import com.cloud.storage.dao.DiskOfferingDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.user.User;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.net.NetUtils;

/**
 * The manager of the core lane: schema at start-up, the create validation, the plugin's own commands, the job sweeper and the background
 * resync. Everything else that is SMB specific belongs to an area lane.
 */
public class FileServerServiceImpl extends ManagerBase implements FileServerService, PluggableService, Configurable {
    /** NetBIOS computer name: at most 15 characters, letters, digits and hyphens, not starting or ending with a hyphen, not all digits. */
    static final Pattern NETBIOS = Pattern.compile("^(?![0-9]+$)[A-Za-z0-9]([A-Za-z0-9-]{0,13}[A-Za-z0-9])?$");
    private static final int SWEEP_SECONDS = 300;

    @Inject
    private SharedFSDao sharedFSDao;
    @Inject
    private AccountManager accountMgr;
    @Inject
    private DomainDao domainDao;
    @Inject
    private DataCenterDao dataCenterDao;
    @Inject
    private NetworkDao networkDao;
    @Inject
    private ServiceOfferingDao serviceOfferingDao;
    @Inject
    private DiskOfferingDao diskOfferingDao;
    @Inject
    private FileServerStore servers;
    @Inject
    private JobStore jobs;
    @Inject
    private HistoryStore history;
    @Inject
    private FileSharesAccess access;
    @Inject
    private FileServerAgent agent;

    private ScheduledExecutorService sweeper;
    private ExecutorService worker;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        sweeper = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("FileShares-Sweeper"));
        worker = Executors.newFixedThreadPool(2, new NamedThreadFactory("FileShares-Agent"));
        return true;
    }

    @Override
    public boolean start() {
        sweeper.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    jobs.sweep(FileSharesConfig.JobTimeout.value(), FileSharesConfig.RESTORE_JOB_KIND, FileSharesConfig.RestoreTimeout.value());
                } catch (RuntimeException e) {
                    logger.warn("File Shares job sweep failed: {}", e.getMessage());
                }
            }
        }, SWEEP_SECONDS, SWEEP_SECONDS, TimeUnit.SECONDS);
        return true;
    }

    @Override
    public boolean stop() {
        sweeper.shutdownNow();
        worker.shutdownNow();
        return true;
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(CreateFileServerCmd.class);
        cmds.add(ListFileServersCmd.class);
        cmds.add(UpdateFileServerCmd.class);
        cmds.add(ListFileServerHistoryCmd.class);
        cmds.add(ListFileServerJobsCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return FileServerService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return FileSharesConfig.keys();
    }

    // ---------------------------------------------------------------- helpers

    /** A zone-scoped setting; a seam for tests. */
    String setting(ConfigKey<String> key, long zoneId) {
        return key.valueIn(zoneId);
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(callerUserId(), caller().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            logger.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    /** The file server of a shared filesystem the caller may see; refuses a stranger's. */
    private FileServer visibleServer(Long sharedFsId) {
        SharedFSVO fs = sharedFsId == null ? null : sharedFSDao.findById(sharedFsId);
        FileServer s = fs == null ? null : servers.findBySharedFs(fs.getId());
        if (s == null) {
            throw refuse("File server not found");
        }
        accountMgr.checkAccess(caller(), null, false, fs);
        return s;
    }

    // ---------------------------------------------------------------- create

    @Override
    public void validateCreate(CreateFileServerCmd cmd) {
        Account owner = accountMgr.getActiveAccountById(cmd.getEntityOwnerId());
        if (owner == null) {
            throw refuse("Account not found");
        }
        access.requireManage(caller(), owner.getDomainId());

        FileServerFlavor flavor = agent.flavor(cmd.getFlavor());
        if (flavor == null) {
            throw refuse("The file server flavour " + cmd.getFlavor() + " is not available (available: " + agent.flavorNames() + ")");
        }
        DataCenter zone = dataCenterDao.findById(cmd.getZoneId());
        if (zone == null) {
            throw refuse("Zone not found");
        }
        ConfigKey<String> templateKey = FileSharesConfig.templateKey(flavor.name());
        if (templateKey == null || StringUtils.isBlank(setting(templateKey, zone.getId()))) {
            throw refuse("No template is set for the " + flavor.name() + " flavour in this zone (" + (templateKey == null ? "" : templateKey.key()) + ")");
        }
        if (!agent.channelAvailable()) {
            throw refuse("The guest agent channel to the gateway is not available on this management server");
        }
        if (!flavor.fsType().name().equalsIgnoreCase(cmd.getFsFormat())) {
            throw refuse("The filesystem of the " + flavor.name() + " flavour is " + flavor.fsType().name().toLowerCase());
        }
        validateOfferings(cmd, flavor, zone);
        validateNetwork(cmd, owner);
        validateIdentityParameters(cmd, owner);
    }

    private void validateOfferings(CreateFileServerCmd cmd, FileServerFlavor flavor, DataCenter zone) {
        ServiceOffering so = serviceOfferingDao.findById(cmd.getServiceOfferingId());
        if (so == null || !FileSharesConfig.allowed(setting(FileSharesConfig.ServiceOfferings, zone.getId()), so.getId(), so.getUuid())) {
            throw refuse("This service offering is not allowed for file servers in this zone");
        }
        if (!so.isOfferHA()) {
            throw refuse("The service offering of a file server must be HA enabled");
        }
        if (so.getCpu() < flavor.minCpu() || so.getRamSize() < flavor.minRamMb()) {
            throw refuse("The " + flavor.name() + " flavour needs at least " + flavor.minCpu() + " vCPU and " + flavor.minRamMb() + " MB of memory");
        }
        DiskOffering dof = diskOfferingDao.findById(cmd.getDiskOfferingId());
        if (dof == null || !FileSharesConfig.allowed(setting(FileSharesConfig.DiskOfferings, zone.getId()), dof.getId(), dof.getUuid())) {
            throw refuse("This disk offering is not allowed for file servers in this zone");
        }
    }

    private void validateNetwork(CreateFileServerCmd cmd, Account owner) {
        NetworkVO network = networkDao.findById(cmd.getNetworkId());
        if (network == null) {
            throw refuse("Network not found");
        }
        if (network.getGuestType() == Network.GuestType.Shared) {
            throw refuse("A file server needs a VPC tier, an Isolated network or an L2 network");
        }
        if (network.getGuestType() == Network.GuestType.L2) {
            if (!NetUtils.isValidIp4(cmd.getIpAddress()) || !NetUtils.isValidIp4Netmask(cmd.getNetmask()) || !NetUtils.isValidIp4(cmd.getGateway())) {
                throw refuse("On an L2 network the address, netmask and gateway of the server are required");
            }
        } else if (StringUtils.isNotBlank(cmd.getIpAddress()) && !NetUtils.isValidIp4(cmd.getIpAddress())) {
            throw refuse("Not an IPv4 address: " + cmd.getIpAddress());
        }
    }

    private void validateIdentityParameters(CreateFileServerCmd cmd, Account owner) {
        if (cmd.getHostname() == null || !NETBIOS.matcher(cmd.getHostname()).matches()) {
            throw refuse("The hostname must be a NetBIOS name: 1 to 15 letters, digits or hyphens, not all digits");
        }
        if (servers.hostnameInUse(owner.getId(), cmd.getHostname())) {
            throw refuse("The account already has a file server with this hostname");
        }
        List<String> dns = FileSharesConfig.parseList(cmd.getDnsServers());
        if (dns.isEmpty() || dns.size() > 4) {
            throw refuse("Give 1 to 4 DNS servers");
        }
        for (String d : dns) {
            if (!NetUtils.isValidIp4(d) && !NetUtils.isValidIp6(d)) {
                throw refuse("Not an IP address: " + d);
            }
        }
        for (String c : FileSharesConfig.parseList(cmd.getAllowedCidrs())) {
            if (!NetUtils.isValidIp4Cidr(c) && !NetUtils.isValidIp6Cidr(c)) {
                throw refuse("Not a CIDR: " + c);
            }
        }
    }

    @Override
    public void recordServer(long sharedFsId, CreateFileServerCmd cmd) {
        NetworkVO network = networkDao.findById(cmd.getNetworkId());
        boolean l2 = network != null && network.getGuestType() == Network.GuestType.L2;
        FileServer s = new FileServer();
        s.sharedFsId = sharedFsId;
        s.flavor = cmd.getFlavor();
        s.hostname = cmd.getHostname();
        s.ipMode = l2 ? "static" : "dhcp";
        s.staticIp = StringUtils.trimToNull(cmd.getIpAddress());
        s.netmask = l2 ? cmd.getNetmask() : null;
        s.gateway = l2 ? cmd.getGateway() : null;
        s.dnsServers = String.join(",", FileSharesConfig.parseList(cmd.getDnsServers()));
        String cidrs = String.join(",", FileSharesConfig.parseList(cmd.getAllowedCidrs()));
        if (cidrs.isEmpty()) {
            cidrs = defaultCidr(network, l2, cmd);
        }
        s.allowedCidrs = cidrs;
        servers.insert(s);
        history.record(s.id, null, "SERVER.CREATE", "File server " + cmd.getName() + " requested (flavour " + s.flavor + ", host " + s.hostname + ")", callerUserId());
        event("FILESHARE.SERVER.CREATE", "Creating file server " + cmd.getName());
    }

    private static String defaultCidr(NetworkVO network, boolean l2, CreateFileServerCmd cmd) {
        if (l2) {
            return NetUtils.getCidrFromGatewayAndNetmask(cmd.getGateway(), cmd.getNetmask());
        }
        return network == null || network.getCidr() == null ? "" : network.getCidr();
    }

    // ---------------------------------------------------------------- read

    @Override
    public FileServerResponse toResponse(long sharedFsId) {
        SharedFSVO fs = sharedFSDao.findById(sharedFsId);
        FileServer s = servers.findBySharedFs(sharedFsId);
        if (fs == null || s == null) {
            throw refuse("File server not found");
        }
        return toResponse(fs, s);
    }

    private FileServerResponse toResponse(SharedFSVO fs, FileServer s) {
        FileServerResponse r = new FileServerResponse();
        r.setId(fs.getUuid());
        r.setName(fs.getName());
        r.setDescription(fs.getDescription());
        r.setState(fs.getState().toString());
        Account a = accountMgr.getAccount(fs.getAccountId());
        r.setAccount(a == null ? null : a.getAccountName());
        DomainVO d = domainDao.findByIdIncludingRemoved(fs.getDomainId());
        r.setDomainId(d == null ? null : d.getUuid());
        r.setDomain(d == null ? null : d.getName());
        DataCenter z = dataCenterDao.findById(fs.getDataCenterId());
        r.setZoneId(z == null ? null : z.getUuid());
        r.setFlavor(s.flavor);
        r.setHostname(s.hostname);
        r.setFqdn(s.fqdn);
        r.setIpMode(s.ipMode);
        r.setIpAddress(s.staticIp);
        r.setNetmask(s.netmask);
        r.setGateway(s.gateway);
        r.setDnsServers(s.dnsServers);
        r.setAllowedCidrs(s.allowedCidrs);
        r.setRealm(s.realm);
        r.setNetbiosDomain(s.netbiosDomain);
        r.setOu(s.ou);
        r.setDirectoryState(s.directoryState);
        r.setHealth(s.health);
        r.setAgentVersion(s.agentVersion);
        r.setCapacityBytes(s.capacityBytes);
        r.setUsedBytes(s.usedBytes);
        r.setLastSeen(date(s.lastSeen));
        r.setCreated(date(s.created));
        return r;
    }

    @Override
    public ListResponse<FileServerResponse> list(ListFileServersCmd cmd) {
        Account c = caller();
        List<Long> domains = access.visibleDomainIds(c);
        Long account = access.restrictToAccount(c);
        long start = cmd.getStartIndex() == null ? 0 : cmd.getStartIndex();
        long size = cmd.getPageSizeVal() == null ? 500 : cmd.getPageSizeVal();
        List<FileServerResponse> out = new ArrayList<>();
        for (FileServer s : servers.list(domains, account, cmd.getKeyword(), cmd.getId(), start, size)) {
            SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
            if (fs != null) {
                out.add(toResponse(fs, s));
            }
        }
        ListResponse<FileServerResponse> page = new ListResponse<>();
        page.setResponses(out, (int) servers.count(domains, account, cmd.getKeyword(), cmd.getId()));
        return page;
    }

    @Override
    public ListResponse<FileServerEventResponse> history(ListFileServerHistoryCmd cmd) {
        FileServer s = visibleServer(cmd.getId());
        SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
        long start = cmd.getStartIndex() == null ? 0 : cmd.getStartIndex();
        long size = cmd.getPageSizeVal() == null ? 500 : cmd.getPageSizeVal();
        List<FileServerEventResponse> out = new ArrayList<>();
        for (HistoryStore.Event e : history.list(s.id, null, start, size)) {
            FileServerEventResponse r = new FileServerEventResponse();
            r.setId(e.uuid);
            r.setFileServerId(fs.getUuid());
            r.setEventType(e.type);
            r.setDescription(e.description);
            User u = e.userId == null ? null : accountMgr.getActiveUser(e.userId);
            r.setUsername(u == null ? null : u.getUsername());
            r.setCreated(date(e.created));
            out.add(r);
        }
        ListResponse<FileServerEventResponse> page = new ListResponse<>();
        page.setResponses(out, (int) history.count(s.id, null));
        return page;
    }

    @Override
    public ListResponse<FileServerJobResponse> jobs(ListFileServerJobsCmd cmd) {
        FileServer s = visibleServer(cmd.getId());
        SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
        long start = cmd.getStartIndex() == null ? 0 : cmd.getStartIndex();
        long size = cmd.getPageSizeVal() == null ? 500 : cmd.getPageSizeVal();
        List<FileServerJobResponse> out = new ArrayList<>();
        for (JobStore.Job j : jobs.list(s.id, cmd.getState(), start, size)) {
            FileServerJobResponse r = new FileServerJobResponse();
            r.setId(j.uuid);
            r.setFileServerId(fs.getUuid());
            r.setKind(j.kind);
            r.setState(j.state);
            r.setRequest(j.requestJson);
            r.setResult(j.resultJson);
            r.setCreated(date(j.created));
            r.setFinished(date(j.finished));
            out.add(r);
        }
        ListResponse<FileServerJobResponse> page = new ListResponse<>();
        page.setResponses(out, (int) jobs.count(s.id, cmd.getState()));
        return page;
    }

    // ---------------------------------------------------------------- update and resync

    @Override
    public FileServerResponse update(UpdateFileServerCmd cmd) {
        FileServer s = visibleServer(cmd.getId());
        SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
        access.requireManage(caller(), fs.getDomainId());

        String dns = null;
        if (cmd.getDnsServers() != null) {
            List<String> list = FileSharesConfig.parseList(cmd.getDnsServers());
            if (list.isEmpty() || list.size() > 4) {
                throw refuse("Give 1 to 4 DNS servers");
            }
            for (String d : list) {
                if (!NetUtils.isValidIp4(d) && !NetUtils.isValidIp6(d)) {
                    throw refuse("Not an IP address: " + d);
                }
            }
            dns = String.join(",", list);
        }
        String cidrs = null;
        if (cmd.getAllowedCidrs() != null) {
            List<String> list = FileSharesConfig.parseList(cmd.getAllowedCidrs());
            if (list.isEmpty()) {
                throw refuse("Give at least one network that may reach the server");
            }
            for (String c : list) {
                if (!NetUtils.isValidIp4Cidr(c) && !NetUtils.isValidIp6Cidr(c)) {
                    throw refuse("Not a CIDR: " + c);
                }
            }
            cidrs = String.join(",", list);
        }
        if (cmd.getDescription() != null) {
            fs.setDescription(cmd.getDescription());
            sharedFSDao.update(fs.getId(), fs);
        }
        if (dns != null || cidrs != null) {
            servers.updateSettings(s.id, dns, cidrs);
            if (fs.getState() == SharedFS.State.Ready) {
                resyncAsync(fs.getId());
            }
        }
        history.record(s.id, null, "SERVER.UPDATE", describeUpdate(cmd), callerUserId());
        event("FILESHARE.SERVER.UPDATE", "Updated file server " + fs.getName());
        return toResponse(fs.getId());
    }

    private static String describeUpdate(UpdateFileServerCmd cmd) {
        List<String> parts = new ArrayList<>();
        if (cmd.getDescription() != null) {
            parts.add("description");
        }
        if (cmd.getDnsServers() != null) {
            parts.add("DNS servers");
        }
        if (cmd.getAllowedCidrs() != null) {
            parts.add("allowed networks");
        }
        return "Changed " + (parts.isEmpty() ? "nothing" : String.join(", ", parts));
    }

    @Override
    public void resyncAsync(long sharedFsId) {
        final Long userId = callerUserId();
        try {
            worker.submit(new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    FileServer s = servers.findBySharedFs(sharedFsId);
                    SharedFSVO fs = sharedFSDao.findById(sharedFsId);
                    if (s == null || fs == null || fs.getVmId() == null) {
                        return;
                    }
                    try {
                        FileServerFlavor f = agent.requireFlavor(s);
                        agent.run(s.id, "apply", "{}", userId, null, job -> {
                            agent.waitForGuestAgent(fs.getVmId());
                            return agent.converge(s, fs.getVmId(), f);
                        });
                    } catch (RuntimeException e) {
                        history.record(s.id, null, "SERVER.APPLY.FAILED", "Could not apply the desired state: " + e.getMessage(), userId);
                    }
                }
            });
        } catch (RuntimeException e) {
            logger.warn("Could not queue the resync of shared filesystem {}: {}", sharedFsId, e.getMessage());
        }
    }
}
