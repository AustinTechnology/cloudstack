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
import java.text.SimpleDateFormat;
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
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.alert.AlertService;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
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
import org.apache.cloudstack.siteconnection.api.command.UpdateSiteConnectionCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionMetricsCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionUsageCmd;
import org.apache.cloudstack.siteconnection.api.command.CreateSiteConnectionScheduleCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionSchedulesCmd;
import org.apache.cloudstack.siteconnection.api.command.UpdateSiteConnectionScheduleCmd;
import org.apache.cloudstack.siteconnection.api.command.DeleteSiteConnectionScheduleCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionMaintenanceCmd;
import org.apache.cloudstack.siteconnection.api.command.ListSiteConnectionEventsCmd;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionActionResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionIpResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionEventResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionJobResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionMaintenanceResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionScheduleResponse;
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
import org.apache.cloudstack.siteconnection.carbon.CarbonDriver;
import org.apache.cloudstack.siteconnection.spi.AddressLookupRegistry;
import org.apache.cloudstack.utils.mailing.MailAddress;
import org.apache.cloudstack.utils.mailing.SMTPMailProperties;
import org.apache.cloudstack.utils.mailing.SMTPMailSender;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.alert.AlertManager;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;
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

    static final ConfigKey<Integer> PingInterval = new ConfigKey<>("Advanced", Integer.class, "site.connection.ping.interval", "120",
            "Seconds between ICMP checks of each site connection's address from the management server. 0 disables ping.", true);
    static final ConfigKey<Integer> SessionInterval = new ConfigKey<>("Advanced", Integer.class, "site.connection.session.interval", "300",
            "Seconds between carrier session checks (connected/disconnected) of each site connection. 0 disables them.", true);
    static final ConfigKey<Integer> SessionIntervalPreferPing = new ConfigKey<>("Advanced", Integer.class, "site.connection.session.interval.preferping", "1800",
            "Seconds between carrier session checks for connections set to prefer ping, while ping answers.", true);
    static final ConfigKey<Integer> OutageInterval = new ConfigKey<>("Advanced", Integer.class, "site.connection.outage.interval", "1800",
            "Seconds between reads of carrier outages and scheduled maintenance for each site connection.", true);
    public static final ConfigKey<String> NotificationEmails = new ConfigKey<>("Advanced", String.class, "site.connection.notification.emails", "",
            "Notification Emails: comma-separated addresses that receive an email when the carrier schedules maintenance on one of this "
                    + "customer's site connections.", true, ConfigKey.Scope.Domain);
    static final ConfigKey<String> NotificationSignature = new ConfigKey<>("Advanced", String.class, "site.connection.notification.signature",
            "Austin Technology", "Signature and sender name used in site connection maintenance emails.", true);
    static final ConfigKey<Integer> MetricsPort = new ConfigKey<>("Advanced", Integer.class, "site.connection.metrics.port", "0",
            "TCP port of the Prometheus endpoint (/metrics) for site connection state, latency, line sync and usage. 0 disables it. "
                    + "Takes effect after a management server restart.", false);
    public static final ConfigKey<String> MetricsAllowed = new ConfigKey<>("Advanced", String.class, "site.connection.metrics.allowed", "127.0.0.1",
            "Comma-separated IP addresses allowed to read the site connection Prometheus endpoint.", true);

    static final ConfigKey<Integer> CarrierCallsPerMinute = new ConfigKey<>("Advanced", Integer.class, "site.connection.carrier.calls.per.minute", "15",
            "Most carrier API calls the monitor makes per minute (session checks first, then outages and usage). Carbon answers 429 when it is exceeded.", true);
    static final ConfigKey<Integer> LookupCallsPerMinute = new ConfigKey<>("Advanced", Integer.class, "site.connection.lookup.calls.per.minute", "5",
            "Most carrier address lookups (Voice emergency locations: nbn LocID search) per provider per minute. They share "
                    + "site.connection.carrier.calls.per.minute with the monitor and go first; over the cap a search answers busy and offers manual entry.", true);
    static final ConfigKey<Integer> SyncDropPercent = new ConfigKey<>("Advanced", Integer.class, "site.connection.sync.drop.percent", "20",
            "Alert when a line state test's downstream sync is this many percent below the connection's 7-day median.", true);

    static final AlertService.AlertType ALERT_TYPE = AlertService.AlertType.generateAlert((short) 120, "ALERT.SITE.CONNECTION");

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
    @Inject
    private AlertManager alertManager;
    @Inject
    private DataCenterDao dataCenterDao;
    @Inject
    private ConfigurationDao configDao;

    private final SiteConnectionStore store = new SiteConnectionStore();
    private ScheduledExecutorService monitorExecutor;
    private ExecutorService pingPool;
    private ExecutorService schedulePool;
    private SiteConnectionMonitor monitor;
    private SiteConnectionMetricsServer metricsServer;
    private SMTPMailSender mailSender;
    private String mailFrom;

    private List<SiteConnectionDriver> drivers = new ArrayList<>();
    /** Core-context registry (Voice DESIGN 21.3a); absent only in a context without the core beans. */
    @Autowired(required = false)
    private AddressLookupRegistry lookupRegistry;
    private final CarrierCallBudget carrierBudget = new CarrierCallBudget();
    private final Set<String> registeredLookups = java.util.concurrent.ConcurrentHashMap.newKeySet();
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
        Map<String, String> configs = configDao.getConfiguration("management-server", params);
        if (StringUtils.isNotBlank(configs.get("alert.smtp.host"))) {
            mailSender = new SMTPMailSender(configs, "alert.smtp");
            mailFrom = configs.get("alert.email.sender");
        }
        return true;
    }

    @Override
    public boolean start() {
        refreshLookups();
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
        pingPool = Executors.newFixedThreadPool(8, new NamedThreadFactory("SiteConnectionPing"));
        schedulePool = Executors.newSingleThreadExecutor(new NamedThreadFactory("SiteConnectionSchedule"));
        monitor = new SiteConnectionMonitor(this, store, pingPool, schedulePool);
        monitorExecutor = Executors.newScheduledThreadPool(1, new NamedThreadFactory("SiteConnectionMonitor"));
        monitorExecutor.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                GlobalLock lock = GlobalLock.getInternLock("site.connection.monitor");
                try {
                    if (lock.lock(0)) {
                        try {
                            monitor.tick();
                        } finally {
                            lock.unlock();
                        }
                    }
                } catch (RuntimeException e) {
                    logger.warn("Site connection monitor pass failed: {}", e.getMessage(), e);
                } finally {
                    lock.releaseRef();
                }
            }
        }, 90, 60, TimeUnit.SECONDS);
        Integer port = MetricsPort.value();
        if (port != null && port > 0) {
            metricsServer = new SiteConnectionMetricsServer(this, store, port);
            metricsServer.start();
        }
        return true;
    }

    @Override
    public boolean stop() {
        if (executor != null) {
            executor.shutdownNow();
        }
        for (ExecutorService e : Arrays.asList(monitorExecutor, pingPool, schedulePool)) {
            if (e != null) {
                e.shutdownNow();
            }
        }
        if (metricsServer != null) {
            metricsServer.stop();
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
        refreshLookups();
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
        refreshLookups();
        return providerDao.findById(p.getId());
    }

    @Override
    public void deleteProvider(String id) {
        SiteConnectionProviderVO p = provider(id);
        for (SiteConnectionVO c : connectionDao.listByProvider(p.getId())) {
            connectionDao.remove(c.getId());
        }
        providerDao.remove(p.getId());
        refreshLookups();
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
            Map<String, String> before = isNew ? null : summary(c);
            Long domainBefore = c.getDomainId();
            apply(c, r, now);
            applyTagAssignment(c, r.tags, domainsByName);
            List<String> changes = isNew ? List.of() : changes(before, summary(c));
            if (c.getDomainId() != null) {
                assigned++;
            }
            if (isNew) {
                c = connectionDao.persist(c);
                store.addEvent(c.getId(), "Carrier", "Service found at " + p.getName() + " (" + StringUtils.defaultString(c.getStatus()) + ")", null);
            } else {
                for (String ch : changes) {
                    store.addEvent(c.getId(), "Carrier", ch, null);
                }
                if (!java.util.Objects.equals(domainBefore, c.getDomainId())) {
                    store.addEvent(c.getId(), "Assignment", StringUtils.defaultString(c.getAssignmentNote(), "Unassigned"), null);
                }
                if (c.getRemoved() != null) {
                    c.setRemoved(null);
                }
                connectionDao.update(c.getId(), c);
            }
        }
        int closed = 0;
        for (SiteConnectionVO c : connectionDao.listByProvider(p.getId())) {
            if (!seen.contains(c.getExternalId())) {
                store.addEvent(c.getId(), "Carrier", "No longer listed by the carrier (closed)", null);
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
        store.addEvent(c.getId(), "Assignment", c.getAssignmentNote(), CallContext.current().getCallingUserId());
        return connectionDao.findById(c.getId());
    }

    /** Fields whose carrier-side change goes into the history. */
    private static Map<String, String> summary(SiteConnectionVO c) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Status", c.getStatus());
        m.put("Plan", c.getPlanName());
        m.put("Speed", c.getSpeedDown() == null ? null : c.getSpeedDown() + "/" + c.getSpeedUp() + " Mbps");
        m.put("Technology", c.getTechnology());
        m.put("IP addresses", c.getIpAddresses());
        m.put("Tags", c.getTags() == null ? null : c.getTags().replace("\n", ", "));
        m.put("Address", c.getAddress());
        return m;
    }

    private static List<String> changes(Map<String, String> before, Map<String, String> after) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : after.entrySet()) {
            String b = before.get(e.getKey());
            if (!java.util.Objects.equals(b, e.getValue())) {
                out.add(e.getKey() + " changed from " + StringUtils.defaultIfBlank(b, "(none)") + " to " + StringUtils.defaultIfBlank(e.getValue(), "(none)"));
            }
        }
        return out;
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
        Action action = findAction(d, p, c, actionId);
        if (action.disruptive != disruptive) {
            throw new InvalidParameterValueException(action.disruptive
                    ? action.name + " interrupts the service; run it with resetSiteConnection"
                    : action.name + " does not interrupt the service; run it with runSiteConnectionTest");
        }
        User user = CallContext.current().getCallingUser();
        return execute(c, p, d, action, user.getId(), caller().getId());
    }

    private Action findAction(SiteConnectionDriver d, SiteConnectionProviderVO p, SiteConnectionVO c, String actionId) {
        List<Action> actions = d.listActions(p, c);
        for (Action a : actions) {
            if (a.id.equalsIgnoreCase(actionId)) {
                return a;
            }
        }
        throw new InvalidParameterValueException("Action " + actionId + " is not available for this connection. Available: "
                + actions.stream().map(a -> a.id).collect(Collectors.joining(", ")));
    }

    private SiteConnectionJobVO execute(SiteConnectionVO c, SiteConnectionProviderVO p, SiteConnectionDriver d, Action action, Long userId, Long accountId) {
        SiteConnectionJobVO job = jobDao.persist(new SiteConnectionJobVO(c.getId(), action.id, action.name, userId, accountId));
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

    /** Runs one recurring diagnostic (from the monitor's schedule thread). */
    void runScheduled(SiteConnectionStore.Schedule s) {
        try {
            SiteConnectionVO c = connectionDao.findById(s.connectionId);
            if (c == null || c.getRemoved() != null) {
                return;
            }
            SiteConnectionProviderVO p = providerOf(c);
            SiteConnectionDriver d = driver(p.getProviderType());
            SiteConnectionJobVO job = execute(c, p, d, findAction(d, p, c, s.action), s.userId, s.accountId);
            SiteConnectionStore.Schedule fresh = store.scheduleByUuid(s.uuid);
            if (fresh != null) {
                fresh.lastJobId = job.getId();
                store.updateSchedule(fresh);
            }
        } catch (RuntimeException e) {
            logger.warn("Scheduled {} on site connection {} failed: {}", s.action, s.connectionId, e.getMessage());
        }
    }

    private void record(SiteConnectionJobVO job, ActionResult r, boolean last) {
        job.setState(r.state);
        job.setResult(StringUtils.abbreviate(r.result, 64));
        job.setExternalRef(r.externalRef);
        job.setOutput(r.outputJson);
        boolean completedNow = last && r.isFinished() && job.getCompleted() == null;
        if (last && r.isFinished()) {
            job.setCompleted(new Date());
        }
        jobDao.update(job.getId(), job);
        if (completedNow) {
            store.addEvent(job.getConnectionId(), "Diagnostic", job.getActionName() + ": " + r.state
                    + (StringUtils.isNotBlank(r.result) && !r.result.equals(r.state) ? " - " + r.result : ""), job.getUserId());
        }
        if (completedNow && "Completed".equals(r.state)) {
            recordMetrics(job);
        }
    }

    /** Stores numeric results (line sync, noise margin...) and alerts on a sudden sync drop. */
    private void recordMetrics(SiteConnectionJobVO job) {
        try {
            SiteConnectionVO c = connectionDao.findByIdIncludingRemoved(job.getConnectionId());
            SiteConnectionProviderVO p = providerOf(c);
            Map<String, Double> m = driver(p.getProviderType()).metrics(job.getAction(), job.getOutput());
            if (m.isEmpty()) {
                return;
            }
            Date now = new Date();
            Double sync = m.get("sync_down");
            if (sync != null) {
                List<Double> past = new ArrayList<>();
                for (SiteConnectionStore.Sample s : store.samples(c.getId(), List.of("sync_down"), new Date(now.getTime() - 7L * 24 * 3600_000L), now)) {
                    if (s.value != null) {
                        past.add(s.value);
                    }
                }
                if (past.size() >= 3) {
                    Collections.sort(past);
                    double median = past.get(past.size() / 2);
                    if (median > 0 && sync < median * (1 - SyncDropPercent.value() / 100.0) && !"Maintenance".equals(store.getState(c.getId()).state)) {
                        sendAlert(c, "Line sync dropped on " + c.getName(), String.format("Downstream sync is %.0f kbps against a 7-day median of %.0f kbps (%s).",
                                sync, median, StringUtils.defaultString(c.getTechnology())));
                    }
                }
            }
            store.addSamples(c.getId(), now, m);
        } catch (RuntimeException e) {
            logger.warn("Could not record metrics of run {}: {}", job.getUuid(), e.getMessage(), e);
        }
    }

    private void fail(SiteConnectionJobVO job, String message) {
        store.addEvent(job.getConnectionId(), "Diagnostic", job.getActionName() + ": failed - " + StringUtils.abbreviate(message, 300), job.getUserId());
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

    // ------------------------------------------------------------------ monitoring support

    List<SiteConnectionVO> activeConnections() {
        return connectionDao.listAll();
    }

    SiteConnectionProviderVO providerFor(SiteConnectionVO c) {
        return providerDao.findById(c.getProviderId());
    }

    SiteConnectionDriver driverFor(SiteConnectionProviderVO p) {
        return driver(p.getProviderType());
    }

    int pingIntervalSeconds() {
        return PingInterval.value() == null ? 0 : PingInterval.value();
    }

    int sessionIntervalSeconds() {
        return SessionInterval.value() == null ? 0 : SessionInterval.value();
    }

    int sessionIntervalPreferPingSeconds() {
        return SessionIntervalPreferPing.value() == null ? 1800 : SessionIntervalPreferPing.value();
    }

    int carrierCallsPerPass() {
        return CarrierCallsPerMinute.value() == null ? 15 : Math.max(1, CarrierCallsPerMinute.value());
    }

    int lookupCallsPerMinute() {
        return LookupCallsPerMinute.value() == null ? 5 : Math.max(0, LookupCallsPerMinute.value());
    }

    /** Takes one slot of the provider's shared per-minute carrier budget (monitor and address lookups). */
    boolean tryCarrierCall(long providerId, boolean lookup) {
        return carrierBudget.tryCall(providerId, lookup, carrierCallsPerPass(), lookupCallsPerMinute());
    }

    int secondsUntilLookup(long providerId) {
        return carrierBudget.secondsUntilLookup(providerId, carrierCallsPerPass(), lookupCallsPerMinute());
    }

    SiteConnectionProviderVO providerById(long id) {
        return providerDao.findById(id);
    }

    List<SiteConnectionVO> connectionsOf(long providerId) {
        return connectionDao.listByProvider(providerId);
    }

    /** Registers one address lookup per enabled Carbon provider and drops the rest (Voice DESIGN 21.3a). */
    synchronized void refreshLookups() {
        if (lookupRegistry == null) {
            return;
        }
        Set<String> now = new HashSet<>();
        try {
            for (SiteConnectionProviderVO p : providerDao.listAll()) {
                if (p.isEnabled() && CarbonDriver.TYPE.equals(p.getProviderType())) {
                    lookupRegistry.register(new SiteConnectionAddressLookup(this, p));
                    now.add(p.getUuid());
                }
            }
        } catch (RuntimeException e) {
            logger.warn("Could not register the site connection address lookups: {}", e.getMessage());
            return;
        }
        for (String old : registeredLookups) {
            if (!now.contains(old)) {
                lookupRegistry.unregister(old);
            }
        }
        registeredLookups.clear();
        registeredLookups.addAll(now);
    }

    int outageIntervalSeconds() {
        return OutageInterval.value() == null ? 1800 : Math.max(300, OutageInterval.value());
    }

    /** First routed IPv4 address on the service (the WAN interface). */
    String defaultPingTarget(SiteConnectionVO c) {
        String[] v = addresses(c);
        return v[0];
    }

    /** {IPv4, IPv6 address, IPv6 prefix} from the stored carrier IP list. */
    String[] addresses(SiteConnectionVO c) {
        String[] out = new String[3];
        if (StringUtils.isBlank(c.getIpAddresses())) {
            return out;
        }
        try {
            for (JsonNode ip : mapper.readTree(c.getIpAddresses())) {
                String a = ip.path("ip").asText(null);
                String type = ip.path("type").asText("").toLowerCase(Locale.ROOT);
                if (a == null) {
                    continue;
                }
                String bare = a.contains("/") ? a.substring(0, a.indexOf('/')) : a;
                if (!a.contains(":")) {
                    if (out[0] == null) {
                        out[0] = bare;
                    }
                } else if (type.contains("pd")) {
                    out[2] = a;
                } else if (out[1] == null) {
                    out[1] = a;
                }
            }
        } catch (IOException e) {
            logger.debug("Unreadable IP list on {}", c);
        }
        return out;
    }

    static String awst(Date d) {
        if (d == null) {
            return "";
        }
        SimpleDateFormat f = new SimpleDateFormat("d MMM yyyy HH:mm");
        f.setTimeZone(TimeZone.getTimeZone("Australia/Perth"));
        return f.format(d) + " AWST";
    }

    void stateChanged(SiteConnectionVO c, String from, String to, String reason) {
        logger.info("Site connection {} changed from {} to {}: {}", c, from, to, reason);
        store.addEvent(c.getId(), "State", from + " to " + to + ": " + reason, null);
        if ("Maintenance".equals(from) && "Connected".equals(to)) {
            return;
        }
        if ("Down".equals(to) || "Issue".equals(to)) {
            sendAlert(c, "Site connection " + to.toLowerCase(Locale.ROOT) + ": " + c.getName(), reason);
        } else if (("Down".equals(from) || "Issue".equals(from)) && "Connected".equals(to)) {
            sendAlert(c, "Site connection restored: " + c.getName(), reason);
        }
    }

    private void sendAlert(SiteConnectionVO c, String subject, String body) {
        try {
            List<DataCenterVO> zones = dataCenterDao.listAll();
            if (zones.isEmpty()) {
                return;
            }
            DomainVO d = c.getDomainId() == null ? null : domainDao.findById(c.getDomainId());
            String full = body + (d != null ? "\nCustomer: " + d.getPath() : "") + "\nService: " + c.getExternalId() + " " + StringUtils.defaultString(c.getServiceIdentifier());
            alertManager.sendAlert(ALERT_TYPE, zones.get(0).getId(), null, StringUtils.abbreviate(subject, 250), full);
        } catch (RuntimeException e) {
            logger.warn("Could not raise site connection alert: {}", e.getMessage());
        }
    }

    /** Emails the customer's Notification Emails about new carrier maintenance; returns true when sent. */
    boolean notifyMaintenance(SiteConnectionVO c, SiteConnectionStore.Maintenance m) {
        if (c.getDomainId() == null || mailSender == null) {
            return false;
        }
        String list = NotificationEmails.valueIn(c.getDomainId());
        if (StringUtils.isBlank(list)) {
            return false;
        }
        Set<MailAddress> to = new HashSet<>();
        for (String a : list.split("[,;\\s]+")) {
            if (a.contains("@")) {
                to.add(new MailAddress(a.trim()));
            }
        }
        if (to.isEmpty()) {
            return false;
        }
        String signature = StringUtils.defaultIfBlank(NotificationSignature.value(), "Austin Technology");
        String window = (m.start != null ? awst(m.start) : "to be confirmed") + " to " + (m.end != null ? awst(m.end) : "to be confirmed");
        StringBuilder b = new StringBuilder();
        b.append("Hello,\n\n");
        b.append("The carrier has scheduled maintenance that will affect one of your internet services. The service may be unavailable during the window below.\n\n");
        b.append("Service: ").append(StringUtils.defaultString(c.getName())).append('\n');
        if (StringUtils.isNotBlank(c.getAddress())) {
            b.append("Address: ").append(c.getAddress()).append('\n');
        }
        if (StringUtils.isNotBlank(c.getServiceIdentifier())) {
            b.append("Circuit: ").append(c.getServiceIdentifier()).append('\n');
        }
        b.append("Window: ").append(window).append('\n');
        b.append("Details: ").append(StringUtils.defaultString(m.title));
        if (StringUtils.isNotBlank(m.summary) && !m.summary.equals(m.title)) {
            b.append(" - ").append(m.summary);
        }
        b.append("\n\nNo action is needed from you. We will be monitoring the service during the window.\n\nRegards,\n").append(signature).append('\n');
        try {
            SMTPMailProperties props = new SMTPMailProperties();
            props.setSender(new MailAddress(StringUtils.defaultIfBlank(mailFrom, "noreply@localhost")));
            props.setFrom(new MailAddress(StringUtils.defaultIfBlank(mailFrom, "noreply@localhost"), signature));
            props.setRecipients(to);
            props.setSubject("Scheduled maintenance: " + StringUtils.abbreviate(StringUtils.defaultString(c.getName()), 80) + " - " + (m.start != null ? awst(m.start) : ""));
            props.setContent(b.toString());
            props.setContentType("text/plain; charset=utf-8");
            mailSender.sendMail(props);
            logger.info("Sent maintenance notice for {} to {} recipient(s)", c, to.size());
            return true;
        } catch (RuntimeException e) {
            logger.warn("Could not send the maintenance notice for {}: {}", c, e.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------------ monitoring APIs

    @Override
    public SiteConnectionVO updateConnection(String id, Boolean preferPing, String pingTarget) {
        SiteConnectionVO c = findAccessible(id);
        SiteConnectionStore.State st = store.getState(c.getId());
        if (preferPing != null) {
            st.preferPing = preferPing;
        }
        if (pingTarget != null) {
            st.pingTarget = StringUtils.isBlank(pingTarget) ? null : pingTarget.trim();
        }
        store.saveState(st);
        store.addEvent(c.getId(), "Settings", "Prefer ping " + (st.preferPing ? "on" : "off") + ", ping target " + StringUtils.defaultIfBlank(st.pingTarget, "WAN address"),
                CallContext.current().getCallingUserId());
        return c;
    }

    @Override
    public List<SiteConnectionStore.Sample> listMetrics(String id, List<String> metrics, Date from, Date to) {
        SiteConnectionVO c = findAccessible(id);
        Date end = to == null ? new Date() : to;
        Date start = from == null ? new Date(end.getTime() - 24 * 3600_000L) : from;
        return store.samples(c.getId(), metrics, start, end);
    }

    @Override
    public List<SiteConnectionStore.Usage> listUsage(String id, Date from, Date to) {
        SiteConnectionVO c = findAccessible(id);
        Date end = to == null ? new Date() : to;
        Date start = from == null ? new Date(end.getTime() - 31L * 24 * 3600_000L) : from;
        return store.usage(c.getId(), start, end);
    }

    @Override
    public SiteConnectionStore.Schedule createSchedule(String id, String action, int intervalHours, Date firstRun) {
        SiteConnectionVO c = findAccessible(id);
        if (intervalHours < 1) {
            throw new InvalidParameterValueException("The interval must be at least 1 hour");
        }
        SiteConnectionProviderVO p = providerOf(c);
        Action a = findAction(driver(p.getProviderType()), p, c, action);
        if (a.disruptive && !accountManager.isRootAdmin(caller().getId())) {
            throw new PermissionDeniedException(a.name + " interrupts the service; only administrators can schedule it");
        }
        Date next = firstRun != null && firstRun.after(new Date()) ? firstRun : new Date(System.currentTimeMillis() + 60_000L);
        store.addEvent(c.getId(), "Schedule", a.name + " scheduled every " + intervalHours + " h", CallContext.current().getCallingUserId());
        return store.createSchedule(c.getId(), a.id, intervalHours, next, CallContext.current().getCallingUserId(), caller().getId());
    }

    @Override
    public List<SiteConnectionStore.Schedule> listSchedules(String connectionId) {
        return store.schedules(findAccessible(connectionId).getId());
    }

    private SiteConnectionStore.Schedule accessibleSchedule(String id) {
        SiteConnectionStore.Schedule s = store.scheduleByUuid(id);
        if (s == null) {
            throw new InvalidParameterValueException("No site connection schedule with ID " + id);
        }
        SiteConnectionVO c = connectionDao.findById(s.connectionId);
        if (c == null) {
            throw new InvalidParameterValueException("The schedule's connection no longer exists");
        }
        findAccessible(c.getUuid());
        if (org.apache.cloudstack.siteconnection.carbon.CarbonDriver.DISRUPTIVE.contains(s.action) && !accountManager.isRootAdmin(caller().getId())) {
            throw new PermissionDeniedException("Only administrators can change a schedule that interrupts the service");
        }
        return s;
    }

    @Override
    public SiteConnectionStore.Schedule updateSchedule(String id, Integer intervalHours, Boolean enabled) {
        SiteConnectionStore.Schedule s = accessibleSchedule(id);
        if (intervalHours != null) {
            if (intervalHours < 1) {
                throw new InvalidParameterValueException("The interval must be at least 1 hour");
            }
            s.intervalHours = intervalHours;
        }
        if (enabled != null) {
            s.enabled = enabled;
            if (enabled && s.nextRun.before(new Date())) {
                s.nextRun = new Date(System.currentTimeMillis() + 60_000L);
            }
        }
        store.updateSchedule(s);
        store.addEvent(s.connectionId, "Schedule", s.action + " schedule " + (s.enabled ? "enabled" : "paused") + ", every " + s.intervalHours + " h",
                CallContext.current().getCallingUserId());
        return store.scheduleByUuid(id);
    }

    @Override
    public void deleteSchedule(String id) {
        SiteConnectionStore.Schedule s = accessibleSchedule(id);
        store.removeSchedule(s.id);
        store.addEvent(s.connectionId, "Schedule", s.action + " schedule deleted", CallContext.current().getCallingUserId());
    }

    @Override
    public List<SiteConnectionStore.Maintenance> listMaintenance(String connectionId, boolean includePast) {
        Date since = includePast ? new Date(System.currentTimeMillis() - 90L * 24 * 3600_000L) : new Date();
        if (StringUtils.isNotBlank(connectionId)) {
            return store.maintenance(findAccessible(connectionId).getId(), since, false);
        }
        Set<Long> visible = new HashSet<>();
        for (SiteConnectionVO c : listConnections(null, null, null, null, null, null, null, null).first()) {
            visible.add(c.getId());
        }
        List<SiteConnectionStore.Maintenance> out = new ArrayList<>();
        for (SiteConnectionStore.Maintenance m : store.maintenance(null, since, false)) {
            if (visible.contains(m.connectionId)) {
                out.add(m);
            }
        }
        return out;
    }

    @Override
    public SiteConnectionScheduleResponse createScheduleResponse(SiteConnectionStore.Schedule s) {
        SiteConnectionScheduleResponse r = new SiteConnectionScheduleResponse();
        r.setId(s.uuid);
        SiteConnectionVO c = connectionDao.findByIdIncludingRemoved(s.connectionId);
        r.setConnectionId(c == null ? null : c.getUuid());
        r.setAction(s.action);
        r.setIntervalHours(s.intervalHours);
        r.setEnabled(s.enabled);
        r.setNextRun(s.nextRun);
        r.setLastRun(s.lastRun);
        r.setCreated(s.created);
        return r;
    }

    @Override
    public SiteConnectionMaintenanceResponse createMaintenanceResponse(SiteConnectionStore.Maintenance m) {
        SiteConnectionMaintenanceResponse r = new SiteConnectionMaintenanceResponse();
        r.setId(m.uuid);
        SiteConnectionVO c = connectionDao.findByIdIncludingRemoved(m.connectionId);
        if (c != null) {
            r.setConnectionId(c.getUuid());
            r.setConnectionName(c.getName());
        }
        r.setKind(m.kind);
        r.setTitle(m.title);
        r.setSummary(m.summary);
        r.setStatus(m.status);
        r.setStart(m.start);
        r.setEnd(m.end);
        r.setNotified(m.notified);
        return r;
    }

    DomainVO domainOf(SiteConnectionVO c) {
        return c.getDomainId() == null ? null : domainDao.findById(c.getDomainId());
    }

    @Override
    public List<SiteConnectionEventResponse> listEvents(String connectionId) {
        SiteConnectionVO c = findAccessible(connectionId);
        List<SiteConnectionEventResponse> out = new ArrayList<>();
        Map<Long, String> users = new HashMap<>();
        for (SiteConnectionStore.Event e : store.events(c.getId(), 500)) {
            SiteConnectionEventResponse r = new SiteConnectionEventResponse();
            r.setTimestamp(e.ts);
            r.setType(e.type);
            r.setDescription(e.description);
            if (e.userId != null) {
                r.setUserName(users.computeIfAbsent(e.userId, k -> {
                    UserVO u = userDao.findByIdIncludingRemoved(k);
                    return u == null ? null : u.getUsername();
                }));
            }
            out.add(r);
        }
        return out;
    }

    @Override
    public SiteConnectionVO findById(long id) {
        return connectionDao.findByIdIncludingRemoved(id);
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
        r.setEffective(p.effective);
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
        String planName = o.available.stream().filter(x -> planRef.equals(x.ref)).map(x -> x.name).findFirst().orElse(planRef);
        store.addEvent(c.getId(), "Plan", "Plan change to " + planName + " requested (" + (now ? "immediately" : "next billing cycle") + ")",
                CallContext.current().getCallingUserId());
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
        String msg = driver(p.getProviderType()).cancel(p, c, closeDate, reason);
        store.addEvent(c.getId(), "Cancellation", "Cancellation requested for " + awst(closeDate).replace(" 08:00 AWST", "").replace(" 00:00 AWST", "")
                + ": " + reason, CallContext.current().getCallingUserId());
        return msg;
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
        String[] addr = addresses(c);
        r.setIpv6Address(addr[1]);
        r.setIpv6Prefix(addr[2]);
        SiteConnectionStore.State st = store.getState(c.getId());
        r.setState(st.state);
        r.setStateReason(st.reason);
        r.setStateChanged(st.changed);
        r.setSessionConnected(st.sessionConnected);
        r.setLastConnected(st.lastConnected);
        r.setPingOk(st.pingOk);
        r.setPingRtt(st.pingRttMs == null ? null : Math.round(st.pingRttMs * 10) / 10.0);
        r.setLastPingOk(st.lastPingOk);
        r.setPingTarget(StringUtils.defaultIfBlank(st.pingTarget, addr[0]));
        r.setPreferPing(st.preferPing);
        for (SiteConnectionStore.Maintenance m : store.maintenance(c.getId(), new Date(), false)) {
            if (m.end == null || m.end.after(new Date())) {
                r.setNextMaintenanceStart(m.start);
                r.setNextMaintenanceEnd(m.end);
                r.setNextMaintenance(m.title);
                break;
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
        cmds.add(UpdateSiteConnectionCmd.class);
        cmds.add(ListSiteConnectionMetricsCmd.class);
        cmds.add(ListSiteConnectionUsageCmd.class);
        cmds.add(CreateSiteConnectionScheduleCmd.class);
        cmds.add(ListSiteConnectionSchedulesCmd.class);
        cmds.add(UpdateSiteConnectionScheduleCmd.class);
        cmds.add(DeleteSiteConnectionScheduleCmd.class);
        cmds.add(ListSiteConnectionMaintenanceCmd.class);
        cmds.add(ListSiteConnectionEventsCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return SiteConnectionService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {SyncInterval, ActionTimeout, HaloClientId, PingInterval, SessionInterval, SessionIntervalPreferPing,
            OutageInterval, NotificationEmails, NotificationSignature, MetricsPort, MetricsAllowed, SyncDropPercent, CarrierCallsPerMinute, LookupCallsPerMinute};
    }
}
