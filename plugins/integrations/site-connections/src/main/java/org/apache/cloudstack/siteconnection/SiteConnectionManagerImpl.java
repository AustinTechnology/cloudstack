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
package org.apache.cloudstack.siteconnection;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.siteconnection.api.command.AddSiteConnectionProviderCmd;
import org.apache.cloudstack.siteconnection.api.command.AssignSiteConnectionCmd;
import org.apache.cloudstack.siteconnection.api.command.CancelSiteConnectionCmd;
import org.apache.cloudstack.siteconnection.api.command.ChangeSiteConnectionPlanCmd;
import org.apache.cloudstack.siteconnection.api.command.DeleteSiteConnectionProviderCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionActionsCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionJobsCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionPlansCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionProvidersCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionsCmd;
import org.apache.cloudstack.siteconnection.api.command.ResetSiteConnectionCmd;
import org.apache.cloudstack.siteconnection.api.command.RunSiteConnectionTestCmd;
import org.apache.cloudstack.siteconnection.api.command.SyncSiteConnectionsCmd;
import org.apache.cloudstack.siteconnection.api.command.UpdateSiteConnectionProviderCmd;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionActionResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionIpResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionJobResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionPlanResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionPlansResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionProviderResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionResponse;
import org.apache.cloudstack.siteconnection.dao.SiteConnectionDao;
import org.apache.cloudstack.siteconnection.dao.SiteConnectionJobDao;
import org.apache.cloudstack.siteconnection.dao.SiteConnectionProviderDao;
import org.apache.cloudstack.siteconnection.driver.Action;
import org.apache.cloudstack.siteconnection.driver.ActionResult;
import org.apache.cloudstack.siteconnection.driver.PlanOptions;
import org.apache.cloudstack.siteconnection.driver.RemoteService;
import org.apache.cloudstack.siteconnection.driver.SiteConnectionDriver;
import org.apache.commons.lang3.StringUtils;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.exception.PermissionDeniedException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.user.User;
import com.cloud.user.UserVO;
import com.cloud.user.dao.UserDao;
import com.cloud.utils.Pair;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.db.GlobalLock;
import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class SiteConnectionManagerImpl extends ManagerBase implements SiteConnectionService, Configurable {

    static final ConfigKey<Integer> SyncInterval = new ConfigKey<>("Advanced", Integer.class, "site.connection.sync.interval", "15",
            "Minutes between carrier syncs of site connections. 0 disables the scheduled sync. Takes effect after a management server restart.", false);
    static final ConfigKey<Integer> ActionTimeout = new ConfigKey<>("Advanced", Integer.class, "site.connection.action.timeout", "300",
            "Seconds to wait for a carrier diagnostic or reset to finish before the run is reported as TimedOut.", true);
    public static final ConfigKey<String> HaloClientId = new ConfigKey<>("Advanced", String.class, "halo.client.id", "",
            "HaloPSA client ID of the customer this domain belongs to (Halo is the customer source of truth).", true, ConfigKey.Scope.Domain);

    private static final Set<String> QUEUE_STATUSES = Set.of("waitingtobequeued", "queued", "inprogress", "pending", "running");

    private static final String SCHEMA = "/org/apache/cloudstack/siteconnection/schema.sql";

    @Inject
    private SiteConnectionProviderDao providerDao;
    @Inject
    private SiteConnectionDao connectionDao;
    @Inject
    private SiteConnectionJobDao jobDao;
    @Inject
    private DomainDao domainDao;
    @Inject
    private UserDao userDao;
    @Inject
    private AccountManager accountManager;

    private List<SiteConnectionDriver> drivers = new ArrayList<>();
    private final ObjectMapper mapper = new ObjectMapper();
    private ScheduledExecutorService executor;

    public void setDrivers(List<SiteConnectionDriver> drivers) {
        this.drivers = drivers;
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        ensureSchema();
        return true;
    }

    @Override
    public boolean start() {
        int minutes = SyncInterval.value() == null ? 0 : SyncInterval.value();
        if (minutes > 0) {
            executor = Executors.newScheduledThreadPool(1, new NamedThreadFactory("SiteConnectionSync"));
            executor.scheduleWithFixedDelay(new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    scheduledSync();
                }
            }, 2, minutes, TimeUnit.MINUTES);
        }
        return true;
    }

    @Override
    public boolean stop() {
        if (executor != null) {
            executor.shutdownNow();
        }
        return true;
    }

    void ensureSchema() {
        String sql;
        try (InputStream in = getClass().getResourceAsStream(SCHEMA)) {
            if (in == null) {
                throw new CloudRuntimeException("Missing " + SCHEMA);
            }
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CloudRuntimeException("Cannot read " + SCHEMA, e);
        }
        StringBuilder clean = new StringBuilder();
        for (String line : sql.split("\n")) {
            if (!line.trim().startsWith("--")) {
                clean.append(line).append('\n');
            }
        }
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            Connection conn = txn.getConnection();
            for (String stmt : clean.toString().split(";")) {
                if (StringUtils.isNotBlank(stmt)) {
                    try (Statement s = conn.createStatement()) {
                        s.execute(stmt);
                    }
                }
            }
        } catch (Exception e) {
            throw new CloudRuntimeException("Cannot create the site connection tables: " + e.getMessage(), e);
        }
    }

    private void scheduledSync() {
        GlobalLock lock = GlobalLock.getInternLock("site.connection.sync");
        try {
            if (!lock.lock(0)) {
                return;
            }
            try {
                for (SiteConnectionProviderVO p : providerDao.listAll()) {
                    if (p.isEnabled()) {
                        try {
                            syncProvider(p);
                        } catch (Exception e) {
                            logger.warn("Site connection sync of {} failed: {}", p, e.getMessage());
                        }
                    }
                }
            } finally {
                lock.unlock();
            }
        } finally {
            lock.releaseRef();
        }
    }

    // ------------------------------------------------------------------ helpers

    SiteConnectionDriver driver(String type) {
        for (SiteConnectionDriver d : drivers) {
            if (d.getProviderType().equalsIgnoreCase(type)) {
                return d;
            }
        }
        throw new InvalidParameterValueException("Unknown connection provider type " + type + "; supported: "
                + drivers.stream().map(SiteConnectionDriver::getProviderType).collect(Collectors.joining(", ")));
    }

    private SiteConnectionProviderVO provider(String id) {
        SiteConnectionProviderVO p = providerDao.findByUuid(id);
        if (p == null || p.getRemoved() != null) {
            throw new InvalidParameterValueException("No connection provider with ID " + id);
        }
        return p;
    }

    private SiteConnectionProviderVO providerOf(SiteConnectionVO c) {
        SiteConnectionProviderVO p = providerDao.findById(c.getProviderId());
        if (p == null) {
            throw new CloudRuntimeException("The connection's provider no longer exists");
        }
        return p;
    }

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    /** Domains whose connections the caller may see; null means all (root admin). */
    private Set<Long> visibleDomains(Account caller) {
        if (accountManager.isRootAdmin(caller.getId())) {
            return null;
        }
        Set<Long> ids = new HashSet<>();
        ids.add(caller.getDomainId());
        if (accountManager.isDomainAdmin(caller.getId())) {
            for (DomainVO d : domainDao.findAllChildren(domainDao.findById(caller.getDomainId()).getPath(), caller.getDomainId())) {
                ids.add(d.getId());
            }
        }
        return ids;
    }

    @Override
    public SiteConnectionVO findAccessible(String id) {
        SiteConnectionVO c = connectionDao.findByUuid(id);
        if (c == null || c.getRemoved() != null) {
            throw new InvalidParameterValueException("No site connection with ID " + id);
        }
        Set<Long> visible = visibleDomains(caller());
        if (visible != null && (c.getDomainId() == null || !visible.contains(c.getDomainId()))) {
            throw new PermissionDeniedException("The caller has no access to site connection " + id);
        }
        return c;
    }

    // ------------------------------------------------------------------ providers

    @Override
    public SiteConnectionProviderVO addProvider(String name, String type, String url, String username, String password, Boolean enabled) {
        SiteConnectionDriver d = driver(type);
        SiteConnectionProviderVO p = new SiteConnectionProviderVO(name, d.getProviderType(),
                StringUtils.defaultIfBlank(url, d.getDefaultUrl()), username, password);
        if (enabled != null) {
            p.setEnabled(enabled);
        }
        d.validate(p);
        p = providerDao.persist(p);
        return p;
    }

    @Override
    public SiteConnectionProviderVO updateProvider(String id, String name, String url, String username, String password, Boolean enabled) {
        SiteConnectionProviderVO p = provider(id);
        boolean credentialsChanged = false;
        if (StringUtils.isNotBlank(name)) {
            p.setName(name);
        }
        if (StringUtils.isNotBlank(url)) {
            p.setUrl(url);
            credentialsChanged = true;
        }
        if (StringUtils.isNotBlank(username)) {
            p.setUsername(username);
            credentialsChanged = true;
        }
        if (StringUtils.isNotBlank(password)) {
            p.setPassword(password);
            credentialsChanged = true;
        }
        if (enabled != null) {
            p.setEnabled(enabled);
        }
        if (credentialsChanged) {
            driver(p.getProviderType()).validate(p);
        }
        providerDao.update(p.getId(), p);
        return providerDao.findById(p.getId());
    }

    @Override
    public void deleteProvider(String id) {
        SiteConnectionProviderVO p = provider(id);
        for (SiteConnectionVO c : connectionDao.listByProvider(p.getId())) {
            connectionDao.remove(c.getId());
        }
        providerDao.remove(p.getId());
    }

    @Override
    public List<SiteConnectionProviderVO> listProviders(String id) {
        if (StringUtils.isNotBlank(id)) {
            return Collections.singletonList(provider(id));
        }
        return providerDao.listAll();
    }

    // ------------------------------------------------------------------ sync

    @Override
    public String sync(String providerId) {
        if (StringUtils.isNotBlank(providerId)) {
            return syncProvider(provider(providerId));
        }
        List<String> out = new ArrayList<>();
        for (SiteConnectionProviderVO p : providerDao.listAll()) {
            if (p.isEnabled()) {
                out.add(p.getName() + ": " + syncProvider(p));
            }
        }
        return out.isEmpty() ? "No enabled connection providers" : String.join("; ", out);
    }

    synchronized String syncProvider(SiteConnectionProviderVO p) {
        Date now = new Date();
        List<RemoteService> remote;
        try {
            remote = driver(p.getProviderType()).listServices(p);
        } catch (RuntimeException e) {
            p.setLastSync(now);
            p.setLastSyncResult(StringUtils.abbreviate("Failed: " + e.getMessage(), 1000));
            providerDao.update(p.getId(), p);
            throw e;
        }
        Map<String, List<DomainVO>> domainsByName = new HashMap<>();
        for (DomainVO d : domainDao.listAll()) {
            domainsByName.computeIfAbsent(d.getName().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(d);
        }
        Set<String> seen = new HashSet<>();
        int created = 0;
        int assigned = 0;
        for (RemoteService r : remote) {
            seen.add(r.externalId);
            SiteConnectionVO c = connectionDao.findByProviderAndExternalId(p.getId(), r.externalId);
            boolean isNew = c == null;
            if (isNew) {
                c = new SiteConnectionVO(p.getId(), r.externalId);
                created++;
            }
            apply(c, r, now);
            applyTagAssignment(c, r.tags, domainsByName);
            if (c.getDomainId() != null) {
                assigned++;
            }
            if (isNew) {
                connectionDao.persist(c);
            } else {
                if (c.getRemoved() != null) {
                    c.setRemoved(null);
                }
                connectionDao.update(c.getId(), c);
            }
        }
        int closed = 0;
        for (SiteConnectionVO c : connectionDao.listByProvider(p.getId())) {
            if (!seen.contains(c.getExternalId())) {
                c.setStatus("closed");
                connectionDao.update(c.getId(), c);
                connectionDao.remove(c.getId());
                closed++;
            }
        }
        String summary = String.format("%d services (%d new, %d no longer listed), %d assigned to a domain, %d unassigned",
                remote.size(), created, closed, assigned, remote.size() - assigned);
        p.setLastSync(now);
        p.setLastSyncResult(summary);
        providerDao.update(p.getId(), p);
        return summary;
    }

    private void apply(SiteConnectionVO c, RemoteService r, Date now) {
        c.setName(r.name);
        c.setConnectionType(r.connectionType);
        c.setAccessType(r.accessType);
        c.setTechnology(r.technology);
        c.setStatus(r.status);
        c.setPlanName(r.planName);
        c.setSpeedDown(r.speedDown);
        c.setSpeedUp(r.speedUp);
        c.setServiceIdentifier(r.serviceIdentifier);
        c.setLocationId(r.locationId);
        c.setAddress(StringUtils.abbreviate(r.address, 500));
        c.setTags(StringUtils.abbreviate(String.join("\n", r.tags), 1000));
        c.setIpAddresses(StringUtils.abbreviate(r.ipAddressesJson, 1000));
        c.setDetails(r.detailsJson);
        c.setLastSynced(now);
    }

    /** A carrier tag equal to a domain name (ignoring case) assigns the connection, unless an admin assigned it by hand. */
    void applyTagAssignment(SiteConnectionVO c, List<String> tags, Map<String, List<DomainVO>> domainsByName) {
        if (c.getAssignment() == SiteConnectionVO.Assignment.MANUAL) {
            return;
        }
        Map<Long, DomainVO> matches = new LinkedHashMap<>();
        List<String> matchedTags = new ArrayList<>();
        for (String t : tags) {
            List<DomainVO> ds = domainsByName.get(t.toLowerCase(Locale.ROOT));
            if (ds != null) {
                matchedTags.add(t);
                for (DomainVO d : ds) {
                    matches.put(d.getId(), d);
                }
            }
        }
        if (matches.size() == 1) {
            DomainVO d = matches.values().iterator().next();
            c.setDomainId(d.getId());
            c.setAssignment(SiteConnectionVO.Assignment.TAG);
            c.setAssignmentNote("Carbon tag " + matchedTags.get(0) + " matches domain " + d.getPath());
        } else {
            c.setDomainId(null);
            c.setAssignment(SiteConnectionVO.Assignment.NONE);
            if (matches.isEmpty()) {
                c.setAssignmentNote(tags.isEmpty() ? "The service has no tags" : "No tag matches a domain name (tags: " + String.join(", ", tags) + ")");
            } else {
                c.setAssignmentNote(StringUtils.abbreviate("Tags match several domains: "
                        + matches.values().stream().map(DomainVO::getPath).collect(Collectors.joining(", ")), 500));
            }
        }
    }

    // ------------------------------------------------------------------ connections

    @Override
    public Pair<List<SiteConnectionVO>, Integer> listConnections(String id, String domainId, Boolean unassigned, String type, String providerId,
                                                                String keyword, Long startIndex, Long pageSize) {
        Account caller = caller();
        Set<Long> visible = visibleDomains(caller);
        Long filterDomain = null;
        if (StringUtils.isNotBlank(domainId)) {
            DomainVO d = domainDao.findByUuid(domainId);
            if (d == null) {
                throw new InvalidParameterValueException("No domain with ID " + domainId);
            }
            accountManager.checkAccess(caller, d);
            filterDomain = d.getId();
        }
        Long filterProvider = StringUtils.isNotBlank(providerId) ? provider(providerId).getId() : null;
        String kw = StringUtils.isBlank(keyword) ? null : keyword.toLowerCase(Locale.ROOT);
        List<SiteConnectionVO> out = new ArrayList<>();
        for (SiteConnectionVO c : connectionDao.listAll()) {
            if (visible != null && (c.getDomainId() == null || !visible.contains(c.getDomainId()))) {
                continue;
            }
            if (StringUtils.isNotBlank(id) && !id.equals(c.getUuid())) {
                continue;
            }
            if (filterDomain != null && !filterDomain.equals(c.getDomainId())) {
                continue;
            }
            if (Boolean.TRUE.equals(unassigned) && c.getDomainId() != null) {
                continue;
            }
            if (StringUtils.isNotBlank(type) && !type.equalsIgnoreCase(c.getConnectionType())) {
                continue;
            }
            if (filterProvider != null && filterProvider != c.getProviderId()) {
                continue;
            }
            if (kw != null) {
                String hay = String.join(" ", Arrays.asList(c.getName(), c.getAddress(), c.getServiceIdentifier(), c.getLocationId(),
                        c.getExternalId(), c.getTags(), c.getIpAddresses(), c.getTechnology(), c.getPlanName())).toLowerCase(Locale.ROOT);
                if (!hay.contains(kw)) {
                    continue;
                }
            }
            out.add(c);
        }
        out.sort(Comparator.comparing((SiteConnectionVO c) -> StringUtils.defaultString(c.getName()).toLowerCase(Locale.ROOT)));
        int total = out.size();
        if (pageSize != null && pageSize > 0) {
            int from = (int) Math.min(total, startIndex == null ? 0 : startIndex);
            int to = (int) Math.min(total, from + pageSize);
            out = new ArrayList<>(out.subList(from, to));
        }
        return new Pair<>(out, total);
    }

    @Override
    public SiteConnectionVO assign(String id, String domainId) {
        SiteConnectionVO c = findAccessible(id);
        if (StringUtils.isNotBlank(domainId)) {
            DomainVO d = domainDao.findByUuid(domainId);
            if (d == null) {
                throw new InvalidParameterValueException("No domain with ID " + domainId);
            }
            c.setDomainId(d.getId());
            c.setAssignment(SiteConnectionVO.Assignment.MANUAL);
            c.setAssignmentNote("Assigned by " + CallContext.current().getCallingUser().getUsername() + " to " + d.getPath());
        } else {
            c.setAssignment(SiteConnectionVO.Assignment.NONE);
            Map<String, List<DomainVO>> domainsByName = new HashMap<>();
            for (DomainVO d : domainDao.listAll()) {
                domainsByName.computeIfAbsent(d.getName().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(d);
            }
            List<String> tags = StringUtils.isBlank(c.getTags()) ? new ArrayList<>() : Arrays.asList(c.getTags().split("\n"));
            applyTagAssignment(c, tags, domainsByName);
        }
        connectionDao.update(c.getId(), c);
        return connectionDao.findById(c.getId());
    }

    // ------------------------------------------------------------------ diagnostics

    @Override
    public List<SiteConnectionActionResponse> listActions(String id) {
        SiteConnectionVO c = findAccessible(id);
        SiteConnectionProviderVO p = providerOf(c);
        List<SiteConnectionActionResponse> out = new ArrayList<>();
        for (Action a : driver(p.getProviderType()).listActions(p, c)) {
            SiteConnectionActionResponse r = new SiteConnectionActionResponse();
            r.setId(a.id);
            r.setName(a.name);
            r.setDescription(a.description);
            r.setDisruptive(a.disruptive);
            out.add(r);
        }
        return out;
    }

    @Override
    public SiteConnectionJobVO runAction(String id, String actionId, boolean disruptive) {
        SiteConnectionVO c = findAccessible(id);
        SiteConnectionProviderVO p = providerOf(c);
        SiteConnectionDriver d = driver(p.getProviderType());
        List<Action> actions = d.listActions(p, c);
        Action action = null;
        for (Action a : actions) {
            if (a.id.equalsIgnoreCase(actionId)) {
                action = a;
            }
        }
        if (action == null) {
            throw new InvalidParameterValueException("Action " + actionId + " is not available for this connection. Available: "
                    + actions.stream().map(a -> a.id).collect(Collectors.joining(", ")));
        }
        if (action.disruptive != disruptive) {
            throw new InvalidParameterValueException(action.disruptive
                    ? action.name + " interrupts the service; run it with resetSiteConnection"
                    : action.name + " does not interrupt the service; run it with runSiteConnectionTest");
        }
        User user = CallContext.current().getCallingUser();
        SiteConnectionJobVO job = jobDao.persist(new SiteConnectionJobVO(c.getId(), action.id, action.name, user.getId(), caller().getId()));
        try {
            ActionResult r = d.startAction(p, c, action);
            long deadline = System.currentTimeMillis() + Math.max(30, ActionTimeout.value()) * 1000L;
            while (!r.isFinished() && StringUtils.isNotBlank(r.externalRef) && System.currentTimeMillis() < deadline) {
                record(job, r, false);
                Thread.sleep(5000);
                r = d.pollAction(p, c, r.externalRef);
            }
            record(job, r, true);
            if (!r.isFinished()) {
                job.setState("TimedOut");
                jobDao.update(job.getId(), job);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(job, "Interrupted");
        } catch (RuntimeException e) {
            fail(job, e.getMessage());
            throw e;
        }
        return jobDao.findById(job.getId());
    }

    private void record(SiteConnectionJobVO job, ActionResult r, boolean last) {
        job.setState(r.state);
        job.setResult(StringUtils.abbreviate(r.result, 64));
        job.setExternalRef(r.externalRef);
        job.setOutput(r.outputJson);
        if (last && r.isFinished()) {
            job.setCompleted(new Date());
        }
        jobDao.update(job.getId(), job);
    }

    private void fail(SiteConnectionJobVO job, String message) {
        job.setState("Failed");
        job.setResult("Error");
        job.setOutput(StringUtils.abbreviate(message, 4000));
        job.setCompleted(new Date());
        jobDao.update(job.getId(), job);
    }

    @Override
    public List<SiteConnectionJobVO> listJobs(String connectionId, String jobId) {
        if (StringUtils.isNotBlank(jobId)) {
            SiteConnectionJobVO j = jobDao.findByUuid(jobId);
            if (j == null) {
                throw new InvalidParameterValueException("No site connection run with ID " + jobId);
            }
            SiteConnectionVO c = connectionDao.findByIdIncludingRemoved(j.getConnectionId());
            findAccessible(c.getUuid());
            return Collections.singletonList(j);
        }
        if (StringUtils.isBlank(connectionId)) {
            throw new InvalidParameterValueException("Pass siteconnectionid or id");
        }
        SiteConnectionVO c = findAccessible(connectionId);
        List<SiteConnectionJobVO> jobs = jobDao.listByConnection(c.getId(), 50);
        refreshUnfinished(c, jobs);
        return jobDao.listByConnection(c.getId(), 50);
    }

    /** Carrier tests can sit in a queue longer than the API waits; read unfinished runs from the last day again. */
    private void refreshUnfinished(SiteConnectionVO c, List<SiteConnectionJobVO> jobs) {
        long dayAgo = System.currentTimeMillis() - 24L * 3600 * 1000;
        SiteConnectionProviderVO p = null;
        for (SiteConnectionJobVO j : jobs) {
            // Also catch runs recorded as Completed while the carrier still reported a queue status (before that was fixed).
            boolean unfinished = "Running".equals(j.getState()) || "TimedOut".equals(j.getState())
                    || "Completed".equals(j.getState()) && QUEUE_STATUSES.contains(StringUtils.defaultString(j.getResult()).toLowerCase(Locale.ROOT));
            if (!unfinished || StringUtils.isBlank(j.getExternalRef()) || j.getCreated().getTime() < dayAgo) {
                continue;
            }
            try {
                if (p == null) {
                    p = providerOf(c);
                }
                ActionResult r = driver(p.getProviderType()).pollAction(p, c, j.getExternalRef());
                if (r.isFinished()) {
                    record(j, r, true);
                } else if (!"TimedOut".equals(j.getState())) {
                    record(j, r, false);
                }
            } catch (RuntimeException e) {
                logger.debug("Could not refresh site connection run {}: {}", j.getUuid(), e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ plans

    @Override
    public SiteConnectionPlansResponse listPlans(String id) {
        SiteConnectionVO c = findAccessible(id);
        SiteConnectionProviderVO p = providerOf(c);
        PlanOptions o = driver(p.getProviderType()).listPlans(p, c);
        SiteConnectionPlansResponse r = new SiteConnectionPlansResponse();
        r.setConnectionId(c.getUuid());
        r.setCurrent(planResponse(o.current));
        r.setAvailable(o.available.stream().map(this::planResponse).collect(Collectors.toList()));
        r.setPending(o.pending.stream().map(this::planResponse).collect(Collectors.toList()));
        r.setUnavailableReason(o.unavailableReason);
        r.setNote(o.note);
        return r;
    }

    private SiteConnectionPlanResponse planResponse(PlanOptions.Plan p) {
        if (p == null) {
            return null;
        }
        SiteConnectionPlanResponse r = new SiteConnectionPlanResponse();
        r.setRef(p.ref);
        r.setName(p.name);
        r.setSpeedDown(p.speedDown);
        r.setSpeedUp(p.speedUp);
        r.setMonthlyCostCents(p.monthlyCostCents);
        r.setImmediate(p.immediate);
        r.setWarning(p.warning);
        return r;
    }

    @Override
    public String changePlan(String id, String planRef, boolean now) {
        SiteConnectionVO c = findAccessible(id);
        SiteConnectionProviderVO p = providerOf(c);
        SiteConnectionDriver d = driver(p.getProviderType());
        PlanOptions o = d.listPlans(p, c);
        if (o.unavailableReason != null) {
            throw new InvalidParameterValueException(o.unavailableReason);
        }
        if (o.available.stream().noneMatch(x -> planRef.equals(x.ref))) {
            throw new InvalidParameterValueException("Plan " + planRef + " is not offered for this connection");
        }
        String msg = d.changePlan(p, c, planRef, now);
        try {
            syncProvider(p);
        } catch (RuntimeException e) {
            logger.debug("Re-sync after plan change failed: {}", e.getMessage());
        }
        return msg;
    }

    @Override
    public String cancel(String id, Date closeDate, String reason) {
        SiteConnectionVO c = findAccessible(id);
        if (closeDate == null || StringUtils.isBlank(reason)) {
            throw new InvalidParameterValueException("closedate and reason are required");
        }
        SiteConnectionProviderVO p = providerOf(c);
        return driver(p.getProviderType()).cancel(p, c, closeDate, reason);
    }

    // ------------------------------------------------------------------ responses

    @Override
    public SiteConnectionResponse createResponse(SiteConnectionVO c) {
        SiteConnectionResponse r = new SiteConnectionResponse();
        r.setId(c.getUuid());
        r.setName(c.getName());
        r.setExternalId(c.getExternalId());
        SiteConnectionProviderVO p = providerDao.findByIdIncludingRemoved(c.getProviderId());
        if (p != null) {
            r.setProviderId(p.getUuid());
            r.setProviderName(p.getName());
            r.setProviderType(p.getProviderType());
        }
        r.setType(c.getConnectionType());
        r.setAccessType(c.getAccessType());
        r.setTechnology(c.getTechnology());
        r.setStatus(c.getStatus());
        r.setPlanName(c.getPlanName());
        r.setSpeedDown(c.getSpeedDown());
        r.setSpeedUp(c.getSpeedUp());
        r.setServiceIdentifier(c.getServiceIdentifier());
        r.setLocationId(c.getLocationId());
        r.setAddress(c.getAddress());
        r.setTags(StringUtils.isBlank(c.getTags()) ? new ArrayList<>() : Arrays.asList(c.getTags().split("\n")));
        List<SiteConnectionIpResponse> ips = new ArrayList<>();
        try {
            if (StringUtils.isNotBlank(c.getIpAddresses())) {
                for (JsonNode ip : mapper.readTree(c.getIpAddresses())) {
                    SiteConnectionIpResponse ir = new SiteConnectionIpResponse();
                    ir.setIp(textOf(ip, "ip"));
                    ir.setType(textOf(ip, "type"));
                    ir.setRdns(textOf(ip, "rdns"));
                    ips.add(ir);
                }
            }
            Map<String, String> details = new LinkedHashMap<>();
            if (StringUtils.isNotBlank(c.getDetails())) {
                flatten("", mapper.readTree(c.getDetails()), details);
            }
            r.setDetails(details);
        } catch (IOException e) {
            logger.debug("Unreadable stored carrier JSON for {}: {}", c, e.getMessage());
        }
        r.setIpAddresses(ips);
        r.setPrimaryIp(ips.isEmpty() ? null : ips.get(0).getIp());
        if (c.getDomainId() != null) {
            DomainVO d = domainDao.findByIdIncludingRemoved(c.getDomainId());
            if (d != null) {
                r.setDomainId(d.getUuid());
                r.setDomainName(d.getName());
                r.setDomainPath(d.getPath());
            }
        }
        r.setAssignment(c.getAssignment().name());
        r.setAssignmentNote(c.getAssignmentNote());
        r.setLastSynced(c.getLastSynced());
        r.setCreated(c.getCreated());
        return r;
    }

    private static String textOf(JsonNode n, String f) {
        JsonNode v = n.get(f);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static void flatten(String prefix, JsonNode n, Map<String, String> out) {
        if (n == null || n.isNull()) {
            return;
        }
        if (n.isObject()) {
            for (Iterator<Map.Entry<String, JsonNode>> it = n.fields(); it.hasNext();) {
                Map.Entry<String, JsonNode> e = it.next();
                flatten(prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey(), e.getValue(), out);
            }
        } else if (n.isValueNode()) {
            out.put(prefix, n.asText());
        } else {
            out.put(prefix, n.toString());
        }
    }

    @Override
    public SiteConnectionProviderResponse createProviderResponse(SiteConnectionProviderVO p) {
        SiteConnectionProviderResponse r = new SiteConnectionProviderResponse();
        r.setId(p.getUuid());
        r.setName(p.getName());
        r.setProviderType(p.getProviderType());
        r.setUrl(p.getUrl());
        r.setUsername(p.getUsername());
        r.setEnabled(p.isEnabled());
        r.setLastSync(p.getLastSync());
        r.setLastSyncResult(p.getLastSyncResult());
        r.setConnectionCount(connectionDao.listByProvider(p.getId()).size());
        r.setCreated(p.getCreated());
        return r;
    }

    @Override
    public SiteConnectionJobResponse createJobResponse(SiteConnectionJobVO j) {
        SiteConnectionJobResponse r = new SiteConnectionJobResponse();
        r.setId(j.getUuid());
        SiteConnectionVO c = connectionDao.findByIdIncludingRemoved(j.getConnectionId());
        if (c != null) {
            r.setConnectionId(c.getUuid());
            r.setConnectionName(c.getName());
        }
        r.setAction(j.getAction());
        r.setActionName(j.getActionName());
        r.setState(j.getState());
        r.setResult(j.getResult());
        r.setOutput(j.getOutput());
        if (j.getUserId() != null) {
            UserVO u = userDao.findByIdIncludingRemoved(j.getUserId());
            if (u != null) {
                r.setUserName(u.getUsername());
            }
        }
        r.setCreated(j.getCreated());
        r.setCompleted(j.getCompleted());
        return r;
    }

    // ------------------------------------------------------------------ plumbing

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(AddSiteConnectionProviderCmd.class);
        cmds.add(UpdateSiteConnectionProviderCmd.class);
        cmds.add(DeleteSiteConnectionProviderCmd.class);
        cmds.add(ListSiteConnectionProvidersCmd.class);
        cmds.add(SyncSiteConnectionsCmd.class);
        cmds.add(ListSiteConnectionsCmd.class);
        cmds.add(AssignSiteConnectionCmd.class);
        cmds.add(ListSiteConnectionActionsCmd.class);
        cmds.add(RunSiteConnectionTestCmd.class);
        cmds.add(ResetSiteConnectionCmd.class);
        cmds.add(ListSiteConnectionJobsCmd.class);
        cmds.add(ListSiteConnectionPlansCmd.class);
        cmds.add(ChangeSiteConnectionPlanCmd.class);
        cmds.add(CancelSiteConnectionCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return SiteConnectionService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {SyncInterval, ActionTimeout, HaloClientId};
    }
}
