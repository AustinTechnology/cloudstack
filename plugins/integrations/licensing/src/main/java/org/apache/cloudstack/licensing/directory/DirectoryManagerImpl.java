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
package org.apache.cloudstack.licensing.directory;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.core.LicensingAccess;
import org.apache.cloudstack.licensing.core.LicensingAlerts;
import org.apache.cloudstack.licensing.directory.api.command.CreateSplaDirectorySourceCmd;
import org.apache.cloudstack.licensing.directory.api.command.DeleteSplaDirectorySourceCmd;
import org.apache.cloudstack.licensing.directory.api.command.ListSplaDirectorySourcesCmd;
import org.apache.cloudstack.licensing.directory.api.command.ListSplaUserCountsCmd;
import org.apache.cloudstack.licensing.directory.api.command.RefreshSplaUserCountsCmd;
import org.apache.cloudstack.licensing.directory.api.command.TestSplaDirectorySourceCmd;
import org.apache.cloudstack.licensing.directory.api.command.UpdateSplaDirectoryCredentialsCmd;
import org.apache.cloudstack.licensing.directory.api.command.UpdateSplaDirectorySourceCmd;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryCredentialsResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryRefreshResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectorySourceResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryTestResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaUserCountResponse;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;

/**
 * The directory lane (DESIGN 6): sources, Graph reads, stored counts, failure handling and the credentials command. Reads only happen when
 * {@code licensing.directory.mode=live}; {@code off} makes no Graph call at all. A failed read is stored as {@code failed} with the error class, the previous
 * good count stays in force (flagged stale by {@link DirectoryUserCountProvider}) and a 126 alert fires on the transition to failing and on recovery.
 * Nothing here ever logs or returns the client secret, a token or a Graph response body.
 */
public class DirectoryManagerImpl extends ManagerBase implements SplaDirectoryService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(DirectoryManagerImpl.class);
    static final String ALERT_KEY = "directory.read";
    static final int PERSISTENT_FAILURE_DAYS = 3;
    private static final int DEFAULT_LIST_DAYS = 31;

    @Inject
    private DirectoryStore store;
    @Inject
    private ProductStore products;
    @Inject
    private LicensingAccess access;
    @Inject
    private HistoryService history;
    @Inject
    private LicensingAlerts alerts;
    @Inject
    private DomainDao domainDao;
    @Inject
    private ConfigurationDao configDao;
    @Inject
    private DirectoryScheduler scheduler;

    private GraphClient graph = new GraphClient(new JdkGraphHttp(), java.time.Clock.systemUTC());

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        return true;
    }

    @Override
    public boolean start() {
        scheduler.start();
        return true;
    }

    @Override
    public boolean stop() {
        scheduler.stop();
        return true;
    }

    // ---------------------------------------------------------------- settings (seams for tests)

    protected boolean live() {
        return DirectoryConfig.live();
    }

    protected String clientId() {
        return DirectoryConfig.GraphClientId.value();
    }

    protected String clientSecret() {
        return DirectoryConfig.GraphClientSecret.value();
    }

    protected Instant now() {
        return Instant.now();
    }

    void setGraph(GraphClient g) {
        this.graph = g;
    }

    // ---------------------------------------------------------------- sources

    @Override
    public List<SplaDirectorySourceResponse> listSources(String id, String domainId, boolean includeRemoved) {
        access.requireAdmin();
        Long domain = domainId == null ? null : domain(domainId).getId();
        List<SplaDirectorySourceResponse> out = new ArrayList<>();
        for (DirectorySource s : store.sources(includeRemoved || id != null)) {
            if ((id != null && !id.equals(s.uuid)) || (domain != null && domain != s.domainId)) {
                continue;
            }
            out.add(toResponse(s));
        }
        return out;
    }

    @Override
    public SplaDirectorySourceResponse createSource(String domainId, String tenantId, String groupId, String groupName, String productKeys, Boolean enabled) {
        access.requireAdmin();
        Domain d = domain(domainId);
        DirectorySource s = new DirectorySource();
        s.domainId = d.getId();
        s.tenantId = requireGuid(tenantId, "tenantid");
        s.groupId = requireGuid(groupId, "groupid");
        s.groupName = StringUtils.abbreviate(StringUtils.trimToNull(groupName), 255);
        s.productKeys = normaliseKeys(productKeys == null ? "rds.sal" : productKeys);
        s.enabled = enabled == null || enabled;
        requireNoOverlap(s, null);
        store.insert(s, access.callerUserId());
        history.record("directory", s.uuid, "SOURCE.CREATE", "Source for " + d.getName() + " counting " + s.productKeys, access.callerUserId());
        event("SPLA.DIRECTORY.CREATE", "Created directory source for domain " + d.getName() + " (" + s.productKeys + ")");
        return toResponse(s);
    }

    @Override
    public SplaDirectorySourceResponse updateSource(String id, String tenantId, String groupId, String groupName, String productKeys, Boolean enabled) {
        access.requireAdmin();
        DirectorySource s = source(id);
        StringBuilder what = new StringBuilder();
        if (tenantId != null && !tenantId.equalsIgnoreCase(s.tenantId)) {
            s.tenantId = requireGuid(tenantId, "tenantid");
            what.append(" tenant");
        }
        if (groupId != null && !groupId.equalsIgnoreCase(s.groupId)) {
            s.groupId = requireGuid(groupId, "groupid");
            what.append(" group");
        }
        if (groupName != null) {
            s.groupName = StringUtils.abbreviate(StringUtils.trimToNull(groupName), 255);
        }
        if (productKeys != null && !normaliseKeys(productKeys).equals(s.productKeys)) {
            s.productKeys = normaliseKeys(productKeys);
            what.append(" products");
        }
        if (enabled != null && enabled != s.enabled) {
            s.enabled = enabled;
            what.append(enabled ? " enabled" : " disabled");
        }
        requireNoOverlap(s, s.id);
        store.update(s);
        Domain d = domainDao.findByIdIncludingRemoved(s.domainId);
        history.record("directory", s.uuid, "SOURCE.UPDATE", "Changed" + (what.length() == 0 ? " display name" : what.toString()), access.callerUserId());
        event("SPLA.DIRECTORY.UPDATE", "Changed directory source of domain " + (d == null ? s.domainId : d.getName()));
        return toResponse(s);
    }

    @Override
    public SplaDirectorySourceResponse deleteSource(String id) {
        access.requireAdmin();
        DirectorySource s = source(id);
        store.remove(s.id, now());
        s.removed = now();
        s.enabled = false;
        history.record("directory", s.uuid, "SOURCE.DELETE", "Ended; stored counts kept", access.callerUserId());
        event("SPLA.DIRECTORY.DELETE", "Ended directory source " + s.uuid);
        return toResponse(s);
    }

    private DirectorySource source(String id) {
        DirectorySource s = id == null ? null : store.findByUuid(id);
        if (s == null || s.removed != null) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Unknown or ended directory source");
        }
        return s;
    }

    private Domain domain(String uuid) {
        Domain d = domainDao.findByUuid(uuid);
        if (d == null) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Unknown domain");
        }
        return d;
    }

    private static String requireGuid(String v, String name) {
        if (!GraphClient.isGuid(v == null ? null : v.trim())) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, name + " must be a GUID");
        }
        return v.trim().toLowerCase();
    }

    /** Every key must be a directory-counted product of the catalogue (basis user_count, assigned from the directory). */
    private String normaliseKeys(String csv) {
        Set<String> keys = new LinkedHashSet<>();
        for (String k : csv.split(",")) {
            String key = k.trim();
            if (key.isEmpty()) {
                continue;
            }
            Product p = products.latest(key);
            if (p == null || !Product.USER_COUNT.equals(p.basis) || !p.usesDirectory()) {
                throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "'" + key + "' is not a user-count product assigned from the directory");
            }
            keys.add(key);
        }
        if (keys.isEmpty()) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "productkeys is empty");
        }
        return String.join(",", keys);
    }

    /** One active source per (domain, product) (DESIGN 6.1). */
    private void requireNoOverlap(DirectorySource s, Long selfId) {
        for (DirectorySource other : store.activeInDomain(s.domainId)) {
            if (selfId != null && other.id == selfId) {
                continue;
            }
            Set<String> shared = new TreeSet<>(other.keys());
            shared.retainAll(s.keys());
            if (!shared.isEmpty()) {
                throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "This domain already has an active directory source for " + String.join(", ", shared));
            }
        }
    }

    // ---------------------------------------------------------------- reads

    @Override
    public SplaDirectoryTestResponse testSource(String id, String tenantId, String groupId) {
        access.requireAdmin();
        requireLive();
        String tenant;
        String group;
        if (id != null) {
            DirectorySource s = source(id);
            tenant = s.tenantId;
            group = s.groupId;
        } else {
            tenant = requireGuid(tenantId, "tenantid");
            group = requireGuid(groupId, "groupid");
        }
        SplaDirectoryTestResponse r = new SplaDirectoryTestResponse();
        try {
            r.setCount(graph.countEnabledMembers(clientId(), clientSecret(), tenant, group));
            r.setStatus(Reading.OK);
        } catch (GraphException e) {
            r.setStatus(Reading.FAILED);
            r.setErrorClass(e.errorClass());
        }
        return r;
    }

    @Override
    public SplaDirectoryRefreshResponse refresh(String id, String domainId) {
        access.requireAdmin();
        requireLive();
        List<DirectorySource> due = new ArrayList<>();
        Long domain = domainId == null ? null : domain(domainId).getId();
        if (id != null) {
            due.add(source(id));
        } else {
            for (DirectorySource s : store.sources(false)) {
                if (s.enabled && (domain == null || domain == s.domainId)) {
                    due.add(s);
                }
            }
        }
        SplaDirectoryRefreshResponse r = readSources(due);
        event("SPLA.DIRECTORY.REFRESH", "Read " + due.size() + " directory source(s)");
        return r;
    }

    private void requireLive() {
        if (!live()) {
            throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "licensing.directory.mode is off: no Graph call is made. Set it to live first");
        }
    }

    /** The daily job: every enabled source that has no read for today yet. Called under the cluster lock by {@link DirectoryScheduler}. */
    void readDue(Instant at) {
        LocalDate today = at.atZone(ZoneOffset.UTC).toLocalDate();
        List<DirectorySource> due = new ArrayList<>();
        for (DirectorySource s : store.sources(false)) {
            if (s.enabled && store.reading(s.id, today) == null) {
                due.add(s);
            }
        }
        readSources(due);
        persistentFailures();
    }

    /** Reads each source once (a failure of one never stops the others), then evaluates the alert. */
    SplaDirectoryRefreshResponse readSources(List<DirectorySource> sources) {
        LocalDate day = now().atZone(ZoneOffset.UTC).toLocalDate();
        int ok = 0;
        int failed = 0;
        for (DirectorySource s : sources) {
            if (readOne(s, day)) {
                ok++;
            } else {
                failed++;
            }
        }
        alertSweep();
        SplaDirectoryRefreshResponse r = new SplaDirectoryRefreshResponse();
        r.setDay(day.toString());
        r.setSources(sources.size());
        r.setOk(ok);
        r.setFailed(failed);
        return r;
    }

    private boolean readOne(DirectorySource s, LocalDate day) {
        Instant at = now();
        String failure;
        try {
            long n = graph.countEnabledMembers(clientId(), clientSecret(), s.tenantId, s.groupId);
            store.saveOk(s.id, day, at, n);
            return true;
        } catch (GraphException e) {
            failure = e.errorClass();
        } catch (RuntimeException e) {
            LOG.warn("Directory read of source {} could not be stored: {}", s.uuid, e.getClass().getSimpleName());
            return false;
        }
        LOG.warn("Directory read of source {} failed: {}", s.uuid, failure);
        try {
            store.saveFailed(s.id, day, at, failure);
        } catch (RuntimeException e) {
            LOG.warn("Directory read failure of source {} could not be stored: {}", s.uuid, e.getClass().getSimpleName());
        }
        return false;
    }

    /** Transition-only 126 alert (DESIGN 10): raised when a source starts failing, and once more when none fails any more. */
    void alertSweep() {
        try {
            Set<String> failing = new TreeSet<>();
            for (DirectorySource s : store.sources(false)) {
                Reading last = s.enabled ? store.latest(s.id) : null;
                if (last != null && !last.ok()) {
                    failing.add(label(s));
                }
            }
            alerts.raiseOnSet(ALERT_KEY, failing, "Directory read failing",
                    added -> "The Entra group count could not be read for " + LicensingAlerts.named(added) + ". The last good count stays in use and is flagged stale. See Licensing > Directory.");
        } catch (RuntimeException e) {
            LOG.warn("Directory alert evaluation failed: {}", e.getMessage());
        }
    }

    /** Daily reminder while a source keeps failing for three days or more (DESIGN 10). */
    void persistentFailures() {
        try {
            Set<String> stuck = new TreeSet<>();
            for (DirectorySource s : store.sources(false)) {
                if (s.enabled && failingDays(s) >= PERSISTENT_FAILURE_DAYS) {
                    stuck.add(label(s));
                }
            }
            if (!stuck.isEmpty()) {
                alerts.raise("Directory read still failing", "No good Entra group count for " + PERSISTENT_FAILURE_DAYS + " or more days: " + LicensingAlerts.named(stuck));
            }
        } catch (RuntimeException e) {
            LOG.warn("Directory persistent-failure check failed: {}", e.getMessage());
        }
    }

    /** Baseline for the transition alert after a start, before the first read changes anything. */
    void baseline() {
        alertSweep();
    }

    /** Consecutive GMT days, newest first, whose read failed. */
    int failingDays(DirectorySource s) {
        int n = 0;
        LocalDate expect = null;
        for (Reading r : store.recent(s.id, 30)) {
            if (r.ok() || (expect != null && !r.day.equals(expect))) {
                break;
            }
            n++;
            expect = r.day.minusDays(1);
        }
        return n;
    }

    private String label(DirectorySource s) {
        Domain d = domainDao.findByIdIncludingRemoved(s.domainId);
        return d == null ? "domain#" + s.domainId : d.getName();
    }

    // ---------------------------------------------------------------- lists

    private SplaDirectorySourceResponse toResponse(DirectorySource s) {
        SplaDirectorySourceResponse r = new SplaDirectorySourceResponse();
        Domain d = domainDao.findByIdIncludingRemoved(s.domainId);
        r.setId(s.uuid);
        r.setDomainId(d == null ? null : d.getUuid());
        r.setDomain(d == null ? null : d.getPath());
        r.setKind(s.kind);
        r.setTenantId(s.tenantId);
        r.setGroupId(s.groupId);
        r.setGroupName(s.groupName);
        r.setProductKeys(s.productKeys);
        r.setEnabled(s.enabled);
        r.setCreated(s.created == null ? null : s.created.toString());
        r.setRemoved(s.removed == null ? null : s.removed.toString());
        if (s.id > 0) {
            Reading last = store.latest(s.id);
            if (last != null) {
                r.setLastReadAt(last.readAt == null ? null : last.readAt.toString());
                r.setLastStatus(last.status);
                r.setLastDay(String.valueOf(last.day));
                r.setLastCount(last.count);
                r.setLastError(last.errorClass);
            }
            Reading ok = store.latestOk(s.id);
            if (ok != null) {
                r.setLastOkDay(String.valueOf(ok.day));
                r.setLastOkCount(ok.count);
            }
            r.setFailingDays(failingDays(s));
        }
        return r;
    }

    @Override
    public List<SplaUserCountResponse> listCounts(String id, String domainId, String from, String to) {
        access.requireAdmin();
        LocalDate end = to == null ? LocalDate.now(ZoneOffset.UTC) : date(to, "to");
        LocalDate start = from == null ? end.minusDays(DEFAULT_LIST_DAYS) : date(from, "from");
        Long domain = domainId == null ? null : domain(domainId).getId();
        List<SplaUserCountResponse> out = new ArrayList<>();
        for (DirectorySource s : store.sources(true)) {
            if ((id != null && !id.equals(s.uuid)) || (domain != null && domain != s.domainId)) {
                continue;
            }
            Domain d = domainDao.findByIdIncludingRemoved(s.domainId);
            for (Reading x : store.range(s.id, start, end)) {
                SplaUserCountResponse r = new SplaUserCountResponse();
                r.setSourceId(s.uuid);
                r.setDomainId(d == null ? null : d.getUuid());
                r.setDomain(d == null ? null : d.getPath());
                r.setDay(String.valueOf(x.day));
                r.setReadAt(x.readAt == null ? null : x.readAt.toString());
                r.setStatus(x.status);
                r.setCount(x.count);
                r.setErrorClass(x.errorClass);
                out.add(r);
            }
        }
        return out;
    }

    private static LocalDate date(String v, String name) {
        try {
            return LocalDate.parse(v);
        } catch (java.time.format.DateTimeParseException e) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, name + " must be a day as yyyy-MM-dd");
        }
    }

    // ---------------------------------------------------------------- credentials (DESIGN 2.4)

    @Override
    public SplaDirectoryCredentialsResponse updateCredentials(String clientId, String clientSecret) {
        access.requireAdmin();
        if (clientId == null && clientSecret == null) {
            return credentialState(); // no parameter: report the state, change nothing (the secret itself is never readable)
        }
        if (clientId != null) {
            configDao.update(DirectoryConfig.GraphClientId.key(), clientId.trim());
        }
        if (clientSecret != null) {
            configDao.update(DirectoryConfig.GraphClientSecret.key(), DirectoryConfig.GraphClientSecret.category(), clientSecret.trim());
        }
        graph.invalidate();
        // The History and the event never carry a value, only which credential changed.
        String changed = (clientId != null ? "client id" : "") + (clientId != null && clientSecret != null ? " and " : "") + (clientSecret != null ? "client secret" : "");
        history.record("directory", "credentials", "CREDENTIALS.UPDATE", "Changed the Graph " + changed, access.callerUserId());
        event("SPLA.DIRECTORY.CREDENTIALS", "Changed the Graph app " + changed);
        return credentialState();
    }

    private SplaDirectoryCredentialsResponse credentialState() {
        SplaDirectoryCredentialsResponse r = new SplaDirectoryCredentialsResponse();
        r.setClientId(StringUtils.defaultString(clientId()));
        r.setSecretSet(StringUtils.isNotEmpty(clientSecret()));
        r.setMode(live() ? "live" : "off");
        return r;
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(access.callerUserId(), org.apache.cloudstack.context.CallContext.current().getCallingAccount().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListSplaDirectorySourcesCmd.class);
        cmds.add(CreateSplaDirectorySourceCmd.class);
        cmds.add(UpdateSplaDirectorySourceCmd.class);
        cmds.add(DeleteSplaDirectorySourceCmd.class);
        cmds.add(TestSplaDirectorySourceCmd.class);
        cmds.add(RefreshSplaUserCountsCmd.class);
        cmds.add(ListSplaUserCountsCmd.class);
        cmds.add(UpdateSplaDirectoryCredentialsCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return SplaDirectoryService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return DirectoryConfig.all();
    }
}
