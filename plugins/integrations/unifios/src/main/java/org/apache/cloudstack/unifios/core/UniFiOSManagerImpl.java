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
package org.apache.cloudstack.unifios.core;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.unifios.api.command.admin.CreateUniFiOSControllerOfferingCmd;
import org.apache.cloudstack.unifios.api.command.admin.DeleteUniFiOSClusterCmd;
import org.apache.cloudstack.unifios.api.command.admin.DeleteUniFiOSControllerOfferingCmd;
import org.apache.cloudstack.unifios.api.command.admin.ListUniFiOSClustersCmd;
import org.apache.cloudstack.unifios.api.command.admin.PurgeUniFiOSControllerCmd;
import org.apache.cloudstack.unifios.api.command.admin.RegisterUniFiOSClusterCmd;
import org.apache.cloudstack.unifios.api.command.admin.RestoreUniFiOSControllerCmd;
import org.apache.cloudstack.unifios.api.command.admin.UpdateUniFiOSClusterCmd;
import org.apache.cloudstack.unifios.api.command.admin.UpdateUniFiOSControllerOfferingCmd;
import org.apache.cloudstack.unifios.api.command.user.CheckUniFiOSControllerNameCmd;
import org.apache.cloudstack.unifios.api.command.user.CreateUniFiOSControllerCmd;
import org.apache.cloudstack.unifios.api.command.user.DeleteUniFiOSControllerCmd;
import org.apache.cloudstack.unifios.api.command.user.ListUniFiOSControllerEventsCmd;
import org.apache.cloudstack.unifios.api.command.user.ListUniFiOSControllerOfferingsCmd;
import org.apache.cloudstack.unifios.api.command.user.ListUniFiOSControllersCmd;
import org.apache.cloudstack.unifios.api.command.user.ListUniFiOSReleasesCmd;
import org.apache.cloudstack.unifios.api.command.user.RestartUniFiOSControllerCmd;
import org.apache.cloudstack.unifios.api.command.user.UploadUniFiOSControllerBackupCmd;
import org.apache.cloudstack.unifios.api.response.UniFiOSClusterResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSControllerEventResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSControllerResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSNameCheckResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSOfferingResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSReleaseResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSUploadResponse;
import org.apache.cloudstack.unifios.cluster.ClusterAdmin;
import org.apache.cloudstack.unifios.core.AccessPolicy.Role;
import org.apache.cloudstack.unifios.core.Db.Row;
import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeApiFactory;
import org.apache.cloudstack.unifios.kube.KubeException;
import org.apache.cloudstack.unifios.kube.KubeObjects;
import org.apache.cloudstack.unifios.kube.KubePaths;
import org.apache.cloudstack.unifios.setup.BackupStaging;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.crypt.DBEncryptionUtil;
import com.cloud.utils.exception.CloudRuntimeException;
import com.google.gson.JsonObject;

/**
 * Commands 1-18 of the UniFi OS plugin (DESIGN 2). Roles: create, list, name check, upload, offerings, releases and history are open to User and
 * Domain Admin (an object is visible to its own account, or to a Domain Admin for the subtree); restart and delete are Domain Admin and up; the rest
 * is root admin. Every refusal for an object the caller cannot see answers "not found", so names cannot be probed across domains. No response ever
 * carries the ServiceAccount token, the setup password or backup bytes.
 */
public class UniFiOSManagerImpl extends ManagerBase implements UniFiOSService, Configurable {
    private static final Logger LOG = LogManager.getLogger(UniFiOSManagerImpl.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    @Inject
    private AccountManager accountManager;
    @Inject
    private DomainDao domainDao;
    @Inject
    private ClusterAdmin clusterAdmin;
    @Inject
    private KubeApiFactory kube;
    @Inject
    private BackupStaging staging;

    private final FirmwareReleases firmware = new FirmwareReleases();

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        return true;
    }

    // ------------------------------------------------------------------ caller

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    AccessPolicy policy() {
        Account a = caller();
        Role role = accountManager.isRootAdmin(a.getId()) ? Role.ROOT_ADMIN : accountManager.isDomainAdmin(a.getId()) ? Role.DOMAIN_ADMIN : Role.USER;
        return new AccessPolicy(role, a.getId(), a.getDomainId(), (parent, child) -> parent == child || domainDao.isChildDomain(parent, child));
    }

    private void requireRoot() {
        if (!policy().isRoot()) {
            throw new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Root Admin may do this");
        }
    }

    private static InvalidParameterValueException notFound(String what) {
        return new InvalidParameterValueException(what + " not found");
    }

    // ------------------------------------------------------------------ controllers: read

    private ControllerRow findVisible(String uuid, AccessPolicy p) {
        Row r = uuid == null ? null : Db.queryOne(Sql.CTL_BY_UUID, uuid);
        if (r == null) {
            throw notFound("UniFi OS controller");
        }
        ControllerRow c = ControllerRow.from(r);
        boolean live = "creating".equals(c.state) || "active".equals(c.state) || "error".equals(c.state);
        if (!p.canSee(c.domainId, c.accountId) || (!p.isRoot() && !live)) {
            throw notFound("UniFi OS controller");
        }
        return c;
    }

    @Override
    public ListResponse<UniFiOSControllerResponse> listControllers(String uuid, String name, String keyword, String state, Long domainId, String accountName, boolean recursive,
            Long startIndex, Long pageSize) {
        AccessPolicy p = policy();
        List<Row> rows;
        if (p.isRoot()) {
            rows = Db.query(Sql.CTL_LIST_ALL);
        } else if (p.isAdmin()) {
            DomainVO d = domainDao.findById(caller().getDomainId());
            rows = Db.query(Sql.CTL_LIST_DOMAIN_TREE, d.getPath() + "%");
        } else {
            rows = Db.query(Sql.CTL_LIST_ACCOUNT, caller().getId());
        }
        String want = state == null ? null : state.toLowerCase(Locale.ROOT);
        if (want != null && !p.isRoot() && !"active".equals(want) && !"creating".equals(want)) {
            want = "none";
        }
        List<ControllerRow> keep = new ArrayList<>();
        for (Row r : rows) {
            ControllerRow c = ControllerRow.from(r);
            boolean live = "creating".equals(c.state) || "active".equals(c.state) || "error".equals(c.state);
            if (!p.isRoot() && !live) {
                continue;
            }
            if (want == null && !(live || "deleting".equals(c.state))) {
                continue;
            }
            if (want != null && !want.equals(c.state)) {
                continue;
            }
            if (uuid != null && !uuid.equals(c.uuid)) {
                continue;
            }
            if (name != null && !c.name.equalsIgnoreCase(name)) {
                continue;
            }
            if (keyword != null && !c.name.contains(keyword.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (domainId != null && c.domainId != domainId) {
                if (!recursive || !domainDao.isChildDomain(domainId, c.domainId)) {
                    continue;
                }
            }
            if (accountName != null && !accountName.equalsIgnoreCase(accountName(c.accountId))) {
                continue;
            }
            keep.add(c);
        }
        int from = startIndex == null ? 0 : (int) Math.min(startIndex, keep.size());
        int size = pageSize == null ? keep.size() : (int) (long) pageSize;
        int to = Math.min(keep.size(), from + Math.max(size, 0));
        Map<Long, OfferingRow> offerings = offeringMap();
        List<UniFiOSControllerResponse> out = new ArrayList<>();
        for (ControllerRow c : keep.subList(from, to)) {
            out.add(toResponse(c, p.isRoot(), offerings));
        }
        ListResponse<UniFiOSControllerResponse> lr = new ListResponse<>();
        lr.setResponses(out, keep.size());
        return lr;
    }

    private Map<Long, OfferingRow> offeringMap() {
        Map<Long, OfferingRow> m = new HashMap<>();
        for (Row r : Db.query(Sql.OFFERING_LIST)) {
            OfferingRow o = OfferingRow.from(r);
            m.put(o.id, o);
        }
        return m;
    }

    private String accountName(long accountId) {
        Row r = Db.queryOne(Sql.CS_ACCOUNT_NAME, accountId);
        return r == null ? null : r.str("account_name");
    }

    private UniFiOSControllerResponse toResponse(ControllerRow c, boolean root, Map<Long, OfferingRow> offerings) {
        UniFiOSControllerResponse r = new UniFiOSControllerResponse();
        Row cluster = Db.queryOne(Sql.CLUSTER_BY_ID, c.clusterId);
        String base = cluster == null ? KubeObjects.DOMAIN : cluster.str("base_domain");
        String host = NameRules.hostname(c.name, base);
        r.setId(c.uuid);
        r.setName(c.name);
        r.setHostname(host);
        r.setInformUrl("http://" + host + ":8080/inform");
        r.setWebUrl("https://" + host);
        Row d = Db.queryOne(Sql.CS_DOMAIN, c.domainId);
        r.setDomainId(d == null ? null : d.str("uuid"));
        r.setDomain(d == null ? null : d.str("name"));
        Row a = Db.queryOne(Sql.CS_ACCOUNT_NAME, c.accountId);
        r.setAccountId(a == null ? null : a.str("uuid"));
        r.setAccount(a == null ? null : a.str("account_name"));
        OfferingRow o = offerings.get(c.offeringId);
        r.setOfferingId(o == null ? null : o.uuid);
        r.setOfferingName(o == null ? null : o.name);
        r.setStatus(c.status);
        r.setStatusDetail(c.statusDetail);
        r.setState(c.state);
        r.setVersion(c.versionRunning != null ? c.versionRunning : c.versionRequested);
        r.setNetworkVersion(c.networkVersion);
        r.setUpdateStatus(c.updateStatus);
        r.setStunPort(c.stunPort);
        r.setSetupMode(c.setupMode);
        r.setSetupState(c.setupState);
        r.setRestoreProgress(c.restoreProgress);
        r.setCreated(c.created == null ? null : Date.from(c.created));
        r.setCreatedBy(userName(c.createdByUserId));
        if (root) {
            r.setClusterId(cluster == null ? null : cluster.str("uuid"));
            r.setClusterName(cluster == null ? null : cluster.str("name"));
            r.setNodeName(c.nodeName);
            r.setUosUuid(c.uosUuid);
            r.setPublished(c.published);
            Row ret = Db.queryOne(Sql.RET_OPEN, c.id);
            r.setPurgeAfter(ret == null ? null : Date.from(ret.instant("purge_after")));
            r.setBillingMapped(Db.tableExists("halo_customer_mapping") && Db.queryOne(Sql.CS_HALO_MAPPED, c.domainId).lng("n", 0) > 0);
        }
        r.setResponseName("unifioscontroller");
        return r;
    }

    private String userName(Long userId) {
        if (userId == null) {
            return null;
        }
        Row u = Db.queryOne(Sql.CS_USER_NAME, userId);
        return u == null ? null : u.str("username");
    }

    @Override
    public UniFiOSNameCheckResponse checkName(String raw) {
        String name = NameRules.normalise(raw);
        NameRules.Reason reason = reasonFor(name);
        UniFiOSNameCheckResponse r = new UniFiOSNameCheckResponse();
        r.setName(name);
        r.setHostname(NameRules.isValid(name) ? NameRules.hostname(name, baseDomain()) : null);
        r.setAvailable(reason == NameRules.Reason.ok);
        r.setReason(reason.name());
        r.setResponseName("unifiosnamecheck");
        return r;
    }

    NameRules.Reason reasonFor(String name) {
        Instant cutoff = Instant.now().minus(Duration.ofDays(UniFiOSConfig.NameQuarantineDays.value()));
        return NameRules.check(name, NameRules.parseExtra(UniFiOSConfig.ReservedNames.value()),
                n -> Db.queryOne(Sql.CTL_NAME_TAKEN, n).lng("n", 0) > 0, n -> Db.queryOne(Sql.CTL_NAME_QUARANTINED, n, cutoff).lng("n", 0) > 0);
    }

    private String baseDomain() {
        List<Row> c = Db.query(Sql.CLUSTER_PLACEMENT_CANDIDATES);
        return c.isEmpty() ? KubeObjects.DOMAIN : c.get(0).str("base_domain");
    }

    @Override
    public ListResponse<UniFiOSControllerEventResponse> listEvents(String controllerUuid, Long startIndex, Long pageSize) {
        AccessPolicy p = policy();
        ControllerRow c = findVisible(controllerUuid, p);
        int offset = startIndex == null ? 0 : (int) (long) startIndex;
        int limit = pageSize == null ? 500 : (int) Math.min(pageSize, 500);
        List<UniFiOSControllerEventResponse> out = new ArrayList<>();
        for (Row r : Db.query(Sql.EVENT_LIST, c.id, limit, offset)) {
            UniFiOSControllerEventResponse e = new UniFiOSControllerEventResponse();
            e.setId(String.valueOf(r.lng("id", 0)));
            e.setCreated(Date.from(r.instant("created")));
            e.setType(r.str("type"));
            e.setDescription(r.str("description"));
            e.setUsername(userName(r.lng("user_id")));
            e.setResponseName("unifioscontrollerevent");
            out.add(e);
        }
        ListResponse<UniFiOSControllerEventResponse> lr = new ListResponse<>();
        lr.setResponses(out, (int) Db.queryOne(Sql.EVENT_COUNT, c.id).lng("n", 0));
        return lr;
    }

    // ------------------------------------------------------------------ controllers: write

    @Override
    public UniFiOSControllerResponse createController(String rawName, String accountName, Long domainId, String offeringUuid, String version, String ownerUsername,
            String password, String consoleName, String backupUploadUuid) {
        AccessPolicy p = policy();
        Account owner = accountManager.finalizeOwner(caller(), accountName, domainId, null);
        if (!p.canCreateFor(owner.getDomainId(), owner.getId())) {
            throw notFound("Account");
        }
        if (!p.isRoot() && !Boolean.TRUE.equals(UniFiOSConfig.Enabled.valueIn(owner.getDomainId()))) {
            throw new InvalidParameterValueException("UniFi OS controllers are not enabled for your domain; ask your provider");
        }
        String name = NameRules.normalise(rawName);
        NameRules.Reason reason = reasonFor(name);
        if (reason != NameRules.Reason.ok) {
            throw new InvalidParameterValueException("The name '" + name + "' cannot be used: " + reason);
        }
        OfferingRow offering = offeringFor(offeringUuid, owner.getDomainId());
        String v = StringUtils.isBlank(version) ? UniFiOSConfig.VersionDefault.value() : version.trim();
        if (!allowedVersions().contains(v)) {
            throw new InvalidParameterValueException("Version " + v + " is not offered; choose one of " + String.join(", ", allowedVersions()));
        }
        Row upload = null;
        String mode = "new";
        if (StringUtils.isNotBlank(backupUploadUuid)) {
            upload = staging.find(backupUploadUuid);
            if (upload == null || upload.lng("account_id", 0) != caller().getId() || !"complete".equals(upload.str("state"))) {
                throw new InvalidParameterValueException("The backup upload was not found or is not complete");
            }
            mode = "unf".equals(upload.str("kind")) ? "restore_unf" : "restore_unifi";
        }
        String user = ownerUsername;
        String pass = password;
        if ("restore_unifi".equals(mode)) {
            // The console keeps the backup's owner and ignores these; they still have to be well-formed.
            user = StringUtils.isBlank(user) ? "owner" : user;
            pass = StringUtils.isBlank(pass) ? randomPassword() : pass;
        }
        if (StringUtils.isBlank(user) || !user.matches("[A-Za-z0-9._@-]{1,64}")) {
            throw new InvalidParameterValueException("ownerusername must be 1-64 characters: letters, digits and . _ @ -");
        }
        if (pass == null || pass.length() < 12 || pass.length() > 128) {
            throw new InvalidParameterValueException("The owner password must be 12-128 characters");
        }
        String console = StringUtils.isBlank(consoleName) ? name : consoleName.trim();
        if (console.length() > 64) {
            throw new InvalidParameterValueException("consolename must be at most 64 characters");
        }
        ClusterRow cluster = placementCluster();
        int limit = UniFiOSConfig.ControllerLimit.valueIn(owner.getDomainId());
        String uuid = UUID.randomUUID().toString();
        final String modeF = mode;
        final String userF = user;
        final String encPass = DBEncryptionUtil.encrypt(pass);
        final Long uploadId = upload == null ? null : upload.lng("id", 0);
        long id;
        try {
            id = Db.inTransaction(conn -> {
                long live = Db.query(conn, Sql.CTL_COUNT_LIVE_IN_DOMAIN, owner.getDomainId()).get(0).lng("n", 0);
                if (limit >= 0 && live >= limit) {
                    throw new InvalidParameterValueException("This domain is limited to " + limit + " UniFi OS controller(s) and already has " + live);
                }
                List<Row> free = Db.query(conn, Sql.STUN_PICK_FREE, cluster.id);
                if (free.isEmpty()) {
                    throw new InvalidParameterValueException("No STUN port is free on the cluster; contact your provider");
                }
                int port = free.get(0).integer("port", 0);
                long newId = Db.insert(conn, Sql.CTL_INSERT, uuid, name, name, owner.getDomainId(), owner.getId(), cluster.id, offering.id, NameRules.namespace(name),
                        KubeObjects.uosUuid(uuid), v, modeF, userF, encPass, console, uploadId, port, callerUserId());
                if (Db.update(conn, Sql.STUN_ALLOCATE, newId, free.get(0).lng("id", 0)) != 1) {
                    throw new CloudRuntimeException("The STUN port was taken at the same moment; try again");
                }
                return newId;
            });
        } catch (CloudRuntimeException e) {
            if (e.getMessage() != null && e.getMessage().contains("Duplicate entry")) {
                throw new InvalidParameterValueException("The name '" + name + "' was taken at the same moment; choose another");
            }
            throw e;
        }
        Events.record(id, Events.CREATED, "Created " + name + " (" + offering.name + ", version " + v + ", " + mode + ")", callerUserId(), caller().getId(), null);
        Events.action(callerUserId(), caller().getId(), Events.EVT_CONTROLLER_CREATE, "UniFi OS controller " + name + " created");
        return toResponse(ControllerRow.from(Db.queryOne(Sql.CTL_BY_ID, id)), p.isRoot(), offeringMap());
    }

    private static String randomPassword() {
        String alphabet = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 24; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private Set<String> allowedVersions() {
        Set<String> s = new LinkedHashSet<>();
        for (String x : UniFiOSConfig.VersionsAllowed.value().split(",")) {
            if (!x.isBlank()) {
                s.add(x.trim());
            }
        }
        return s;
    }

    /** The one cluster new controllers go to. v1 refuses when there are several, or when the cluster is not healthy. */
    private ClusterRow placementCluster() {
        List<Row> c = Db.query(Sql.CLUSTER_PLACEMENT_CANDIDATES);
        if (c.isEmpty()) {
            throw new InvalidParameterValueException("No UniFi OS cluster is available; contact your provider");
        }
        if (c.size() > 1) {
            throw new CloudRuntimeException("More than one UniFi OS cluster accepts new controllers; v1 supports exactly one");
        }
        ClusterRow cl = ClusterRow.from(c.get(0));
        if (!cl.aclOk) {
            throw new InvalidParameterValueException("STUN ACL missing on the cluster tier; contact your provider");
        }
        if (!"ok".equals(cl.health)) {
            throw new InvalidParameterValueException("The UniFi OS cluster is not ready (" + cl.health + (cl.healthDetail == null ? "" : ": " + cl.healthDetail) + ")");
        }
        return cl;
    }

    private OfferingRow offeringFor(String uuid, long domainId) {
        Row r = uuid == null ? null : Db.queryOne(Sql.OFFERING_BY_UUID, uuid);
        if (r == null) {
            throw notFound("Offering");
        }
        OfferingRow o = OfferingRow.from(r);
        if (!o.active || !offeringVisible(o.id, domainId)) {
            throw notFound("Offering");
        }
        return o;
    }

    /** No domain rows means every domain; otherwise the domain or one of its ancestors must be listed. */
    boolean offeringVisible(long offeringId, long domainId) {
        List<Row> rows = Db.query(Sql.OFFERING_DOMAINS, offeringId);
        if (rows.isEmpty()) {
            return true;
        }
        Set<Long> allowed = new LinkedHashSet<>();
        for (Row r : rows) {
            allowed.add(r.lng("domain_id", 0));
        }
        Long d = domainId;
        while (d != null) {
            if (allowed.contains(d)) {
                return true;
            }
            DomainVO dv = domainDao.findById(d);
            d = dv == null || dv.getParent() == null || dv.getParent() == 0L ? null : dv.getParent();
        }
        return false;
    }

    @Override
    public UniFiOSControllerResponse restartController(String uuid) {
        AccessPolicy p = policy();
        ControllerRow c = findVisible(uuid, p);
        if (!p.canOperate(c.domainId, c.accountId)) {
            throw new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Domain Admin may restart a controller");
        }
        if (!"active".equals(c.state)) {
            throw new InvalidParameterValueException("A controller can be restarted only while it is active (it is " + c.state + ")");
        }
        ClusterRow cl = ClusterRow.from(Db.queryOne(Sql.CLUSTER_BY_ID, c.clusterId));
        KubeApi api = kube.open(cl);
        JsonObject ann = new JsonObject();
        ann.addProperty(KubeObjects.ANN_RESTARTED_AT, Instant.now().toString());
        JsonObject meta = new JsonObject();
        meta.add("annotations", ann);
        JsonObject tpl = new JsonObject();
        tpl.add("metadata", meta);
        JsonObject spec = new JsonObject();
        spec.add("template", tpl);
        JsonObject patch = new JsonObject();
        patch.add("spec", spec);
        try {
            api.mergePatch(KubePaths.statefulSet(c.namespace, "uos"), patch);
        } catch (KubeException e) {
            throw new CloudRuntimeException("Could not restart the controller: " + e.getMessage());
        }
        Events.record(c.id, Events.RESTARTED, "Restart requested", callerUserId(), caller().getId(), null);
        Events.action(callerUserId(), caller().getId(), Events.EVT_CONTROLLER_RESTART, "UniFi OS controller " + c.name + " restarted");
        return toResponse(c, p.isRoot(), offeringMap());
    }

    @Override
    public void deleteController(String uuid, String confirmName) {
        AccessPolicy p = policy();
        ControllerRow c = findVisible(uuid, p);
        if (!p.canOperate(c.domainId, c.accountId)) {
            throw new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Domain Admin may delete a controller");
        }
        if (!c.name.equals(NameRules.normalise(confirmName))) {
            throw new InvalidParameterValueException("confirmname must equal the controller name");
        }
        Instant purgeAfter = Instant.now().plus(Duration.ofDays(UniFiOSConfig.DeleteRetentionDays.value()));
        boolean moved = Db.inTransaction(conn -> {
            if (Db.update(conn, Sql.CTL_UPDATE_DELETING, c.id) != 1) {
                return false;
            }
            Db.insert(conn, Sql.RET_INSERT, c.id, callerUserId(), purgeAfter, null, null, null);
            Db.update(conn, Sql.STUN_HOLD, c.id);
            Db.update(conn, Sql.CTL_WIPE_PASSWORD, c.id);
            return true;
        });
        if (!moved) {
            throw new InvalidParameterValueException("The controller is already " + c.state);
        }
        Events.record(c.id, Events.DELETED, "Deleted; kept until " + purgeAfter, callerUserId(), caller().getId(), null);
        Events.action(callerUserId(), caller().getId(), Events.EVT_CONTROLLER_DELETE, "UniFi OS controller " + c.name + " deleted");
    }

    @Override
    public UniFiOSControllerResponse restoreController(String uuid) {
        requireRoot();
        Row r = Db.queryOne(Sql.CTL_BY_UUID, uuid);
        if (r == null) {
            throw notFound("UniFi OS controller");
        }
        ControllerRow c = ControllerRow.from(r);
        Row ret = Db.queryOne(Sql.RET_OPEN, c.id);
        if (!"retained".equals(c.state) || ret == null || !ret.instant("purge_after").isAfter(Instant.now())) {
            throw new InvalidParameterValueException("Only a retained controller before its purge date can be restored");
        }
        long live = Db.queryOne(Sql.CTL_COUNT_LIVE_IN_DOMAIN, c.domainId).lng("n", 0);
        int limit = UniFiOSConfig.ControllerLimit.valueIn(c.domainId);
        String warn = limit >= 0 && live >= limit ? "; the domain is over its limit of " + limit : "";
        Db.inTransaction(conn -> {
            if (Db.update(conn, Sql.CTL_RESTORE, c.id) != 1) {
                throw new InvalidParameterValueException("The controller is no longer retained");
            }
            Db.update(conn, Sql.STUN_UNHOLD, c.id);
            Db.update(conn, Sql.RET_RESTORE, callerUserId(), ret.lng("id", 0));
            return null;
        });
        Events.record(c.id, Events.RESTORED, "Restored" + warn, callerUserId(), caller().getId(), null);
        Events.action(callerUserId(), caller().getId(), Events.EVT_CONTROLLER_RESTORE, "UniFi OS controller " + c.name + " restored");
        return toResponse(ControllerRow.from(Db.queryOne(Sql.CTL_BY_ID, c.id)), true, offeringMap());
    }

    @Override
    public void purgeController(String uuid, String confirmName) {
        requireRoot();
        Row r = Db.queryOne(Sql.CTL_BY_UUID, uuid);
        if (r == null) {
            throw notFound("UniFi OS controller");
        }
        ControllerRow c = ControllerRow.from(r);
        if (!"retained".equals(c.state)) {
            throw new InvalidParameterValueException("Only a retained controller can be purged");
        }
        if (!c.name.equals(NameRules.normalise(confirmName))) {
            throw new InvalidParameterValueException("confirmname must equal the controller name");
        }
        Db.update(Sql.CTL_UPDATE_STATE, "purging", c.id);
        Events.record(c.id, Events.PURGE_STARTED, "Purge requested", callerUserId(), caller().getId(), null);
        Events.action(callerUserId(), caller().getId(), Events.EVT_CONTROLLER_PURGE, "UniFi OS controller " + c.name + " purge requested");
    }

    // ------------------------------------------------------------------ upload

    @Override
    public UniFiOSUploadResponse uploadBackup(String uploadUuid, String filename, Long size, String sha256, Integer idx, String chunk, boolean last) {
        AccessPolicy p = policy();
        if (!p.isRoot() && !Boolean.TRUE.equals(UniFiOSConfig.Enabled.valueIn(caller().getDomainId()))) {
            throw new InvalidParameterValueException("UniFi OS controllers are not enabled for your domain; ask your provider");
        }
        String id = uploadUuid;
        if (StringUtils.isBlank(id)) {
            if (filename == null || size == null || sha256 == null) {
                throw new InvalidParameterValueException("The first chunk needs filename, size and sha256");
            }
            id = staging.begin(caller().getDomainId(), caller().getId(), callerUserId(), filename, size, sha256, UniFiOSConfig.BackupMaxMb.value());
        }
        Row up = staging.find(id);
        if (up == null || up.lng("account_id", 0) != caller().getId()) {
            throw notFound("Upload");
        }
        if (chunk != null) {
            staging.put(up, idx == null ? 0 : idx, chunk, last);
            up = staging.find(id);
        }
        UniFiOSUploadResponse r = new UniFiOSUploadResponse();
        r.setUploadId(id);
        r.setState(up.str("state"));
        r.setChunks(up.integer("chunks", 0));
        r.setKind(up.str("kind"));
        r.setResponseName("unifiosupload");
        return r;
    }

    // ------------------------------------------------------------------ offerings

    @Override
    public List<UniFiOSOfferingResponse> listOfferings(String uuid) {
        AccessPolicy p = policy();
        List<UniFiOSOfferingResponse> out = new ArrayList<>();
        for (Row r : Db.query(Sql.OFFERING_LIST)) {
            OfferingRow o = OfferingRow.from(r);
            if (uuid != null && !uuid.equals(o.uuid)) {
                continue;
            }
            if (!p.isRoot() && (!o.active || !offeringVisible(o.id, caller().getDomainId()))) {
                continue;
            }
            out.add(offeringResponse(o, p.isRoot()));
        }
        return out;
    }

    private UniFiOSOfferingResponse offeringResponse(OfferingRow o, boolean root) {
        UniFiOSOfferingResponse r = new UniFiOSOfferingResponse();
        r.setId(o.uuid);
        r.setName(o.name);
        r.setDisplayText(o.displayText);
        r.setMeterKey(o.meterKey);
        r.setRamLimit(o.ramLimitMb);
        r.setRamRequest(o.ramRequestMb);
        r.setCpuLimit(o.cpuLimitMilli);
        r.setCpuRequest(o.cpuRequestMilli);
        r.setVolumeGb(o.volumeGb);
        r.setPriceMonthlyEx(o.priceMonthlyEx.stripTrailingZeros().scale() < 2 ? o.priceMonthlyEx.setScale(2).toPlainString() : o.priceMonthlyEx.stripTrailingZeros().toPlainString());
        r.setSortKey(o.sortKey);
        r.setActive(o.active);
        if (root) {
            List<String> ids = new ArrayList<>();
            for (Row d : Db.query(Sql.OFFERING_DOMAINS, o.id)) {
                DomainVO dv = domainDao.findById(d.lng("domain_id", 0));
                if (dv != null) {
                    ids.add(dv.getUuid());
                }
            }
            r.setDomainIds(String.join(",", ids));
            r.setInUse(Db.queryOne(Sql.OFFERING_USED, o.id).lng("n", 0) > 0);
        }
        r.setResponseName("unifiosoffering");
        return r;
    }

    private static BigDecimal price(String s) {
        try {
            BigDecimal b = new BigDecimal(s.trim());
            if (b.signum() < 0 || b.scale() > 6 || b.precision() - b.scale() > 8) {
                throw new NumberFormatException();
            }
            return b;
        } catch (NumberFormatException | NullPointerException e) {
            throw new InvalidParameterValueException("pricemonthlyex must be a non-negative amount with at most 6 decimals");
        }
    }

    private static void checkSizes(int ramLimit, int ramRequest, int cpuLimit, int cpuRequest, int volumeGb, String meterKey) {
        if (ramLimit < 256 || ramRequest < 64 || ramRequest > ramLimit) {
            throw new InvalidParameterValueException("RAM must be at least 256 MiB, and the request must not exceed the limit");
        }
        if (cpuLimit < 100 || cpuRequest < 10 || cpuRequest > cpuLimit) {
            throw new InvalidParameterValueException("CPU must be at least 100 millicores, and the request must not exceed the limit");
        }
        if (volumeGb < 1 || volumeGb > 2000) {
            throw new InvalidParameterValueException("volumegb must be 1-2000");
        }
        if (meterKey == null || !meterKey.matches("[a-z0-9]{1,32}")) {
            throw new InvalidParameterValueException("meterkey must be 1-32 characters of a-z and 0-9");
        }
    }

    private List<Long> domainIds(String uuids) {
        List<Long> ids = new ArrayList<>();
        if (StringUtils.isNotBlank(uuids)) {
            for (String u : uuids.split(",")) {
                DomainVO d = domainDao.findByUuid(u.trim());
                if (d == null) {
                    throw notFound("Domain " + u.trim());
                }
                ids.add(d.getId());
            }
        }
        return ids;
    }

    @Override
    public UniFiOSOfferingResponse createOffering(String name, String displayText, String meterKey, int ramLimitMb, Integer ramRequestMb, int cpuLimitMilli, Integer cpuRequestMilli,
            int volumeGb, String priceMonthlyEx, Integer sortKey, Boolean active, String domainUuids) {
        requireRoot();
        int ramReq = ramRequestMb == null ? ramLimitMb * 6 / 10 : ramRequestMb;
        int cpuReq = cpuRequestMilli == null ? Math.min(250, cpuLimitMilli) : cpuRequestMilli;
        checkSizes(ramLimitMb, ramReq, cpuLimitMilli, cpuReq, volumeGb, meterKey);
        if (StringUtils.isBlank(name) || Db.queryOne(Sql.OFFERING_BY_NAME, name) != null) {
            throw new InvalidParameterValueException("An offering needs a unique name");
        }
        BigDecimal pr = price(priceMonthlyEx);
        List<Long> domains = domainIds(domainUuids);
        String uuid = UUID.randomUUID().toString();
        long id = Db.insert(Sql.OFFERING_INSERT, uuid, name, displayText, meterKey, ramLimitMb, ramReq, cpuLimitMilli, cpuReq, volumeGb, pr, sortKey == null ? 100 : sortKey,
                active == null || active ? 1 : 0);
        for (Long d : domains) {
            Db.update(Sql.OFFERING_DOMAIN_INSERT, id, d);
        }
        Events.action(callerUserId(), caller().getId(), Events.EVT_OFFERING_CREATE, "UniFi OS offering " + name + " created");
        return offeringResponse(OfferingRow.from(Db.queryOne(Sql.OFFERING_BY_ID, id)), true);
    }

    @Override
    public UniFiOSOfferingResponse updateOffering(String uuid, String name, String displayText, String meterKey, Integer ramLimitMb, Integer ramRequestMb, Integer cpuLimitMilli,
            Integer cpuRequestMilli, Integer volumeGb, String priceMonthlyEx, Integer sortKey, Boolean active, String domainUuids) {
        requireRoot();
        Row r = Db.queryOne(Sql.OFFERING_BY_UUID, uuid);
        if (r == null) {
            throw notFound("Offering");
        }
        OfferingRow o = OfferingRow.from(r);
        boolean used = Db.queryOne(Sql.OFFERING_USED, o.id).lng("n", 0) > 0;
        int ramL = ramLimitMb == null ? o.ramLimitMb : ramLimitMb;
        int ramR = ramRequestMb == null ? o.ramRequestMb : ramRequestMb;
        int cpuL = cpuLimitMilli == null ? o.cpuLimitMilli : cpuLimitMilli;
        int cpuR = cpuRequestMilli == null ? o.cpuRequestMilli : cpuRequestMilli;
        int vol = volumeGb == null ? o.volumeGb : volumeGb;
        String mk = meterKey == null ? o.meterKey : meterKey;
        BigDecimal pr = priceMonthlyEx == null ? o.priceMonthlyEx : price(priceMonthlyEx);
        boolean lockedChange = ramL != o.ramLimitMb || ramR != o.ramRequestMb || cpuL != o.cpuLimitMilli || cpuR != o.cpuRequestMilli || vol != o.volumeGb
                || !mk.equals(o.meterKey) || pr.compareTo(o.priceMonthlyEx) != 0;
        if (lockedChange) {
            if (used) {
                throw new InvalidParameterValueException("This offering is used by a controller, so its sizes, meter key and price are locked: copy the offering instead");
            }
            checkSizes(ramL, ramR, cpuL, cpuR, vol, mk);
            Db.update(Sql.OFFERING_UPDATE_LOCKED, mk, ramL, ramR, cpuL, cpuR, vol, pr, o.id);
        }
        String nm = name == null ? o.name : name;
        if (!nm.equals(o.name) && Db.queryOne(Sql.OFFERING_BY_NAME, nm) != null) {
            throw new InvalidParameterValueException("An offering with that name exists");
        }
        Db.update(Sql.OFFERING_UPDATE_FREE, nm, displayText == null ? o.displayText : displayText, sortKey == null ? o.sortKey : sortKey,
                (active == null ? o.active : active) ? 1 : 0, o.id);
        if (domainUuids != null) {
            List<Long> domains = domainIds(domainUuids);
            Db.update(Sql.OFFERING_DOMAIN_CLEAR, o.id);
            for (Long d : domains) {
                Db.update(Sql.OFFERING_DOMAIN_INSERT, o.id, d);
            }
        }
        Events.action(callerUserId(), caller().getId(), Events.EVT_OFFERING_UPDATE, "UniFi OS offering " + nm + " updated");
        return offeringResponse(OfferingRow.from(Db.queryOne(Sql.OFFERING_BY_ID, o.id)), true);
    }

    @Override
    public void deleteOffering(String uuid) {
        requireRoot();
        Row r = Db.queryOne(Sql.OFFERING_BY_UUID, uuid);
        if (r == null) {
            throw notFound("Offering");
        }
        OfferingRow o = OfferingRow.from(r);
        if (Db.queryOne(Sql.OFFERING_USED, o.id).lng("n", 0) > 0) {
            throw new InvalidParameterValueException("This offering is used by a controller; set active=false instead");
        }
        Db.update(Sql.OFFERING_DOMAIN_CLEAR, o.id);
        Db.update(Sql.OFFERING_DELETE, o.id);
        Events.action(callerUserId(), caller().getId(), Events.EVT_OFFERING_DELETE, "UniFi OS offering " + o.name + " deleted");
    }

    @Override
    public List<UniFiOSReleaseResponse> listReleases() {
        boolean root = policy().isRoot();
        Set<String> allowed = allowedVersions();
        Map<String, FirmwareReleases.Release> published = new HashMap<>();
        List<FirmwareReleases.Release> all = firmware.published();
        for (FirmwareReleases.Release rel : all) {
            published.put(rel.version, rel);
        }
        List<UniFiOSReleaseResponse> out = new ArrayList<>();
        for (String v : allowed) {
            out.add(release(v, published.get(v), true));
        }
        if (root) {
            for (FirmwareReleases.Release rel : all) {
                if (!allowed.contains(rel.version)) {
                    out.add(release(rel.version, rel, false));
                }
            }
        }
        return out;
    }

    private UniFiOSReleaseResponse release(String version, FirmwareReleases.Release rel, boolean allowed) {
        UniFiOSReleaseResponse r = new UniFiOSReleaseResponse();
        r.setVersion(version);
        r.setReleaseDate(rel == null || rel.created == null ? null : Date.from(rel.created));
        r.setIsDefault(version.equals(UniFiOSConfig.VersionDefault.value()));
        r.setAllowed(allowed);
        r.setResponseName("unifiosrelease");
        return r;
    }

    // ------------------------------------------------------------------ clusters

    @Override
    public UniFiOSClusterResponse registerCluster(String name, String kubernetesClusterUuid, Long ingressIpId, int stunPortStart, int stunPortEnd) {
        requireRoot();
        if (StringUtils.isBlank(name) || name.length() > 64) {
            throw new InvalidParameterValueException("name must be 1-64 characters");
        }
        String uuid = clusterAdmin.register(name, kubernetesClusterUuid, ingressIpId, stunPortStart, stunPortEnd);
        Events.action(callerUserId(), caller().getId(), Events.EVT_CLUSTER_REGISTER, "UniFi OS cluster " + name + " registered");
        return clusterResponse(ClusterRow.from(Db.queryOne(Sql.CLUSTER_BY_UUID, uuid)));
    }

    @Override
    public List<UniFiOSClusterResponse> listClusters(String uuid) {
        requireRoot();
        List<UniFiOSClusterResponse> out = new ArrayList<>();
        for (Row r : Db.query(Sql.CLUSTER_LIST)) {
            ClusterRow c = ClusterRow.from(r);
            if (uuid == null || uuid.equals(c.uuid)) {
                out.add(clusterResponse(c));
            }
        }
        return out;
    }

    private ClusterRow clusterByUuid(String uuid) {
        Row r = uuid == null ? null : Db.queryOne(Sql.CLUSTER_BY_UUID, uuid);
        if (r == null) {
            throw notFound("UniFi OS cluster");
        }
        return ClusterRow.from(r);
    }

    private UniFiOSClusterResponse clusterResponse(ClusterRow c) {
        UniFiOSClusterResponse r = new UniFiOSClusterResponse();
        r.setId(c.uuid);
        r.setName(c.name);
        Row k = Db.queryOne(Sql.CS_K8S, c.kubernetesClusterId);
        r.setKubernetesClusterId(k == null ? null : k.str("uuid"));
        r.setKubernetesClusterName(k == null ? null : k.str("name"));
        r.setApiUrl(c.apiUrl);
        Row ip = Db.queryOne(Sql.CS_IP, c.ingressIpId);
        r.setIngressIpAddress(ip == null ? null : ip.str("public_ip_address"));
        r.setBaseDomain(c.baseDomain);
        r.setStunPortStart(c.stunPortStart);
        r.setStunPortEnd(c.stunPortEnd);
        r.setFreeStunPorts((int) Db.queryOne(Sql.STUN_FREE_COUNT, c.id).lng("n", 0));
        r.setPlacement(c.placement);
        r.setHealth(c.health);
        r.setHealthDetail(c.healthDetail);
        r.setAclOk(c.aclOk);
        r.setControllers((int) Db.queryOne(Sql.CLUSTER_LIVE_CONTROLLERS, c.id).lng("n", 0));
        List<String> nodes = new ArrayList<>();
        for (Row n : Db.query(Sql.CLUSTER_NODE_COUNTS, c.id)) {
            nodes.add(n.str("node_name") + ": " + n.lng("n", 0));
        }
        r.setNodePods(String.join(", ", nodes));
        r.setLastReconcile(c.lastReconcile == null ? null : Date.from(c.lastReconcile));
        r.setResponseName("unifioscluster");
        return r;
    }

    @Override
    public UniFiOSClusterResponse updateCluster(String uuid, String name, String placement, Boolean rebootstrap, Integer stunPortEnd) {
        requireRoot();
        ClusterRow c = clusterByUuid(uuid);
        if (name != null) {
            Db.update(Sql.CLUSTER_UPDATE_NAME, name, c.id);
        }
        if (placement != null) {
            if (!"enabled".equals(placement) && !"disabled".equals(placement)) {
                throw new InvalidParameterValueException("placement must be enabled or disabled");
            }
            Db.update(Sql.CLUSTER_UPDATE_PLACEMENT, placement, c.id);
        }
        if (stunPortEnd != null) {
            if (stunPortEnd < c.stunPortEnd || stunPortEnd > 65535 || stunPortEnd - c.stunPortStart + 1 > 5000) {
                throw new InvalidParameterValueException("The STUN range can only be extended, to at most 5000 ports and port 65535");
            }
            for (int port = c.stunPortEnd + 1; port <= stunPortEnd; port++) {
                Db.update(Sql.STUN_SEED, c.id, port);
            }
            Db.update(Sql.CLUSTER_UPDATE_RANGE, stunPortEnd, c.id);
        }
        if (Boolean.TRUE.equals(rebootstrap)) {
            clusterAdmin.rebootstrap(c);
        }
        Events.action(callerUserId(), caller().getId(), Events.EVT_CLUSTER_UPDATE, "UniFi OS cluster " + c.name + " updated");
        return clusterResponse(clusterByUuid(uuid));
    }

    @Override
    public void deleteCluster(String uuid) {
        requireRoot();
        ClusterRow c = clusterByUuid(uuid);
        long live = Db.queryOne(Sql.CLUSTER_LIVE_CONTROLLERS, c.id).lng("n", 0);
        if (live > 0) {
            throw new InvalidParameterValueException("The cluster still has " + live + " controller(s) that are not purged");
        }
        clusterAdmin.removeBootstrap(c);
        Db.update(Sql.CLUSTER_REMOVE, c.id);
        Events.action(callerUserId(), caller().getId(), Events.EVT_CLUSTER_DELETE, "UniFi OS cluster " + c.name + " deleted");
    }

    // ------------------------------------------------------------------ PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListUniFiOSControllersCmd.class);
        cmds.add(CheckUniFiOSControllerNameCmd.class);
        cmds.add(CreateUniFiOSControllerCmd.class);
        cmds.add(RestartUniFiOSControllerCmd.class);
        cmds.add(DeleteUniFiOSControllerCmd.class);
        cmds.add(ListUniFiOSControllerEventsCmd.class);
        cmds.add(ListUniFiOSControllerOfferingsCmd.class);
        cmds.add(ListUniFiOSReleasesCmd.class);
        cmds.add(UploadUniFiOSControllerBackupCmd.class);
        cmds.add(RegisterUniFiOSClusterCmd.class);
        cmds.add(ListUniFiOSClustersCmd.class);
        cmds.add(UpdateUniFiOSClusterCmd.class);
        cmds.add(DeleteUniFiOSClusterCmd.class);
        cmds.add(CreateUniFiOSControllerOfferingCmd.class);
        cmds.add(UpdateUniFiOSControllerOfferingCmd.class);
        cmds.add(DeleteUniFiOSControllerOfferingCmd.class);
        cmds.add(RestoreUniFiOSControllerCmd.class);
        cmds.add(PurgeUniFiOSControllerCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return UniFiOSService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return UniFiOSConfig.all();
    }
}
