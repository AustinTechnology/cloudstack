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
package org.apache.cloudstack.halopsa.core;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.api.command.AddHaloProviderCmd;
import org.apache.cloudstack.halopsa.core.api.command.CreateHaloCustomerMappingCmd;
import org.apache.cloudstack.halopsa.core.api.command.DeleteHaloProviderCmd;
import org.apache.cloudstack.halopsa.core.api.command.EndHaloCustomerMappingCmd;
import org.apache.cloudstack.halopsa.core.api.command.ImportHaloCustomerMappingsCmd;
import org.apache.cloudstack.halopsa.core.api.command.ListHaloClientsCmd;
import org.apache.cloudstack.halopsa.core.api.command.ListHaloCustomerMappingsCmd;
import org.apache.cloudstack.halopsa.core.api.command.ListHaloHistoryCmd;
import org.apache.cloudstack.halopsa.core.api.command.ListHaloOutboxCmd;
import org.apache.cloudstack.halopsa.core.api.command.ListHaloProvidersCmd;
import org.apache.cloudstack.halopsa.core.api.command.ListHaloSyncStatusCmd;
import org.apache.cloudstack.halopsa.core.api.command.RunHaloSyncCmd;
import org.apache.cloudstack.halopsa.core.api.command.TestHaloProviderCmd;
import org.apache.cloudstack.halopsa.core.api.command.UpdateHaloProviderCmd;
import org.apache.cloudstack.halopsa.core.api.command.VoidHaloCustomerMappingCmd;
import org.apache.cloudstack.halopsa.core.api.response.HaloClientResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloHistoryResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloMappingImportResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloMappingImportRowResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloMappingResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloOutboxResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloProviderResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloProviderTestResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloSyncStatusResponse;
import org.apache.cloudstack.halopsa.core.client.HaloConnection;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.core.mapping.MappingImporter;
import org.apache.cloudstack.halopsa.core.mapping.MappingServiceImpl;
import org.apache.cloudstack.halopsa.core.metrics.HaloMetricsImpl;
import org.apache.cloudstack.halopsa.core.metrics.HaloMetricsServer;
import org.apache.cloudstack.halopsa.core.schema.SchemaInstaller;
import org.apache.cloudstack.halopsa.core.sync.ClientCacheSync;
import org.apache.cloudstack.halopsa.core.sync.SyncSchedulerImpl;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.exception.PermissionDeniedException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.component.ManagerBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * HaloPSA core manager (DESIGN section 1). Owns the schema install, the provider and its encrypted credentials, the Halo client cache, the dated customer
 * mapping, History, sync status and the outbox views, and starts the shared poll framework and the metrics endpoint. The other lanes plug in through
 * the interfaces in {@code org.apache.cloudstack.halopsa.spi}.
 */
public class HaloPsaCoreManagerImpl extends ManagerBase implements HaloPsaCoreService, Configurable {
    private static final Logger LOG = LogManager.getLogger(HaloPsaCoreManagerImpl.class);

    @Inject
    private CoreWiring wiring;
    @Inject
    private ProviderStore providers;
    @Inject
    private MappingServiceImpl mappings;
    @Inject
    private SyncSchedulerImpl scheduler;
    @Inject
    private HaloMetricsImpl metrics;
    @Inject
    private HaloAlerts alerts;
    @Inject
    private DomainDao domainDao;
    @Inject
    private AccountManager accountManager;

    private HaloMetricsServer metricsServer;
    private ClientCacheSync clientSync;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        return true;
    }

    @Override
    public boolean start() {
        clientSync = new ClientCacheSync(wiring.client(), mappings, alerts);
        scheduler.register(ClientCacheSync.STREAM, () -> Duration.ofSeconds(HaloConfig.PollClients.value() == null ? 86400 : HaloConfig.PollClients.value()), clientSync);
        scheduler.start();
        Integer port = HaloConfig.MetricsPort.value();
        if (port != null && port > 0) {
            metricsServer = new HaloMetricsServer(port, HaloConfig.MetricsAllowed::value, this::renderMetrics);
            metricsServer.start();
        }
        return true;
    }

    @Override
    public boolean stop() {
        scheduler.stop();
        if (metricsServer != null) {
            metricsServer.stop();
        }
        return true;
    }

    /** In-memory counters plus the durable sync-health and outbox gauges read from the database (so every management server reports the same). */
    String renderMetrics() {
        StringBuilder b = new StringBuilder(metrics.render());
        b.append("# TYPE halopsa_sync_last_success_timestamp_seconds gauge\n");
        StringBuilder fails = new StringBuilder("# TYPE halopsa_sync_consecutive_failures gauge\n");
        for (Row r : HaloDb.query("SELECT stream, last_success, consecutive_failures FROM cloud.halo_sync_cursor")) {
            String l = "{stream=\"" + r.str("stream").replace("\"", "") + "\"}";
            if (r.instant("last_success") != null) {
                b.append("halopsa_sync_last_success_timestamp_seconds").append(l).append(' ').append(r.instant("last_success").getEpochSecond()).append('\n');
            }
            fails.append("halopsa_sync_consecutive_failures").append(l).append(' ').append(r.integer("consecutive_failures", 0)).append('\n');
        }
        b.append(fails);
        b.append("# TYPE halopsa_outbox_rows gauge\n");
        for (Row r : HaloDb.query("SELECT feature, state, COUNT(*) AS n FROM cloud.halo_outbox GROUP BY feature, state")) {
            b.append("halopsa_outbox_rows{feature=\"").append(r.str("feature")).append("\",state=\"").append(r.str("state")).append("\"} ").append(r.lng("n", 0)).append('\n');
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ helpers

    private static Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private boolean isRootAdmin() {
        return accountManager.isRootAdmin(caller().getId());
    }

    private static Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(callerUserId(), caller().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    // ------------------------------------------------------------------ providers

    private static HaloProviderResponse toResponse(ProviderStore.Provider p) {
        HaloProviderResponse r = new HaloProviderResponse();
        r.setId(p.uuid);
        r.setName(p.name);
        r.setBaseUrl(p.baseUrl);
        r.setAuthUrl(p.authUrl);
        r.setTenant(p.tenant);
        r.setClientId(p.clientId);
        r.setScope(p.scope);
        r.setEnabled(p.enabled);
        r.setCreated(date(p.created));
        r.setUpdated(date(p.updated));
        return r;
    }

    private static String requireUrl(String v, String what) {
        if (StringUtils.isBlank(v) || !v.trim().toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw new InvalidParameterValueException(what + " must be an https URL");
        }
        return v.trim();
    }

    @Override
    public HaloProviderResponse addProvider(String name, String baseUrl, String authUrl, String tenant, String clientId, String clientSecret, String scope, Boolean enabled) {
        String base = requireUrl(baseUrl, "baseurl");
        String auth = StringUtils.isBlank(authUrl) ? base + "/auth" : requireUrl(authUrl, "authurl");
        ProviderStore.Provider p = providers.add(name, base, auth, tenant, clientId, clientSecret, StringUtils.defaultIfBlank(scope, "all"), enabled == null || enabled);
        event(EVENT_PROVIDER_ADD, "Added HaloPSA provider " + name);
        return toResponse(p);
    }

    @Override
    public HaloProviderResponse updateProvider(String id, String name, String baseUrl, String authUrl, String tenant, String clientId, String clientSecret, String scope, Boolean enabled) {
        ProviderStore.Provider p = providers.update(id, name, baseUrl == null ? null : requireUrl(baseUrl, "baseurl"), authUrl == null ? null : requireUrl(authUrl, "authurl"),
                tenant, clientId, clientSecret, scope, enabled);
        event(EVENT_PROVIDER_UPDATE, "Updated HaloPSA provider " + p.name + (StringUtils.isNotEmpty(clientSecret) ? " (secret replaced)" : ""));
        return toResponse(p);
    }

    @Override
    public void deleteProvider(String id) {
        ProviderStore.Provider p = providers.find(id);
        if (p == null) {
            throw new InvalidParameterValueException("Unknown HaloPSA provider");
        }
        providers.delete(id);
        event(EVENT_PROVIDER_DELETE, "Deleted HaloPSA provider " + p.name);
    }

    @Override
    public List<HaloProviderResponse> listProviders(String id) {
        List<HaloProviderResponse> out = new ArrayList<>();
        for (ProviderStore.Provider p : providers.list(id)) {
            out.add(toResponse(p));
        }
        return out;
    }

    @Override
    public HaloProviderTestResponse testProvider(String id, String baseUrl, String authUrl, String tenant, String clientId, String clientSecret, String scope) {
        HaloConnection c;
        if (id != null) {
            c = providers.connectionOf(id);
            if (c == null) {
                throw new InvalidParameterValueException("Unknown HaloPSA provider");
            }
        } else {
            if (StringUtils.isAnyBlank(baseUrl, clientId, clientSecret)) {
                throw new InvalidParameterValueException("Give a provider id, or baseurl, clientid and clientsecret to test an unsaved provider");
            }
            String base = requireUrl(baseUrl, "baseurl");
            c = new HaloConnection(base, StringUtils.isBlank(authUrl) ? null : requireUrl(authUrl, "authurl"), tenant, clientId, clientSecret, scope);
        }
        HaloProviderTestResponse r = new HaloProviderTestResponse();
        try {
            wiring.restClient().checkToken(c);
            JsonNode me = wiring.restClient().getWith(c, "Agent/me", null, CallClass.INTERACTIVE);
            r.setSuccess(true);
            r.setMessage("Token obtained and Agent/me read");
            if (me != null) {
                r.setAgentName(HaloJson.text(me, "name"));
                r.setAgentId(HaloJson.idOrNull(me, "id"));
            }
        } catch (HaloApiException e) {
            r.setSuccess(false);
            r.setMessage(e.getMessage());
        }
        return r;
    }

    // ------------------------------------------------------------------ clients

    @Override
    public List<HaloClientResponse> listClients(boolean refresh, Long id, String keyword) {
        if (refresh) {
            if (clientSync == null) {
                clientSync = new ClientCacheSync(wiring.client(), mappings, alerts);
            }
            try {
                clientSync.refresh();
            } catch (HaloApiException e) {
                throw new com.cloud.utils.exception.CloudRuntimeException("Could not refresh the Halo client cache: " + e.getMessage());
            }
        }
        StringBuilder sql = new StringBuilder("SELECT * FROM cloud.halo_client_cache WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (id != null) {
            sql.append(" AND halo_client_id = ?");
            args.add(id);
        }
        if (StringUtils.isNotBlank(keyword)) {
            sql.append(" AND name LIKE ?");
            args.add("%" + keyword.trim() + "%");
        }
        sql.append(" ORDER BY name");
        List<HaloClientResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), args.toArray())) {
            HaloClientResponse c = new HaloClientResponse();
            c.setId(r.lng("halo_client_id"));
            c.setName(r.str("name"));
            c.setInactive(r.bool("inactive"));
            c.setTopLevelId(r.lng("toplevel_id"));
            c.setRefreshed(date(r.instant("refreshed")));
            out.add(c);
        }
        return out;
    }

    // ------------------------------------------------------------------ mappings

    private HaloMappingResponse toResponse(MappingRow m, Instant now) {
        HaloMappingResponse r = new HaloMappingResponse();
        r.setId(m.getUuid());
        r.setHaloClientId(m.getHaloClientId());
        r.setHaloClientName(m.getHaloClientName());
        r.setScope(m.getScope().name().toLowerCase());
        r.setDomainId(m.getDomainUuid());
        if (m.getDomainId() != null) {
            DomainVO d = domainDao.findById(m.getDomainId());
            r.setDomainPath(d == null ? null : d.getPath());
            if (m.getDomainUuid() == null && d != null) {
                r.setDomainId(d.getUuid());
            }
        }
        r.setProjectId(m.getProjectUuid());
        r.setResourceType(m.getResourceType());
        r.setResourceId(m.getResourceUuid());
        r.setServiceClass(m.getServiceClass().db());
        r.setBillable(m.isBillable());
        r.setHaloSiteId(m.getHaloSiteId());
        r.setHaloRecurringInvoiceId(m.getHaloRecurringInvoiceId());
        r.setValidFrom(date(m.getValidFrom()));
        r.setValidTo(date(m.getValidTo()));
        r.setVoided(m.isVoided());
        r.setState(stateOf(m, now));
        r.setNote(m.getNote());
        return r;
    }

    static String stateOf(MappingRow m, Instant now) {
        if (m.isVoided()) {
            return "void";
        }
        if (m.getValidFrom().isAfter(now)) {
            return "future";
        }
        return m.getValidTo() != null && !now.isBefore(m.getValidTo()) ? "ended" : "current";
    }

    /** A Domain Admin sees only rows inside their own domain tree; a root admin sees everything. */
    private boolean visible(MappingRow m) {
        if (isRootAdmin()) {
            return true;
        }
        Long d = m.getDomainId();
        long mine = caller().getDomainId();
        return d != null && (d == mine || domainDao.isChildDomain(mine, d));
    }

    @Override
    public List<HaloMappingResponse> listMappings(String id, String domainId, Long haloClientId, String state) {
        Instant now = Instant.now();
        Long domainFilter = null;
        if (StringUtils.isNotBlank(domainId)) {
            DomainVO d = domainDao.findByUuid(domainId);
            if (d == null) {
                throw new InvalidParameterValueException("Unknown domain " + domainId);
            }
            domainFilter = d.getId();
        }
        List<HaloMappingResponse> out = new ArrayList<>();
        for (MappingRow m : mappings.allRows()) {
            if (id != null && !id.equals(m.getUuid())) {
                continue;
            }
            if (domainFilter != null && !domainFilter.equals(m.getDomainId())) {
                continue;
            }
            if (haloClientId != null && m.getHaloClientId() != haloClientId) {
                continue;
            }
            String st = stateOf(m, now);
            if (StringUtils.isNotBlank(state) && !"all".equalsIgnoreCase(state) && !state.equalsIgnoreCase(st)) {
                continue;
            }
            if (!visible(m)) {
                continue;
            }
            out.add(toResponse(m, now));
        }
        return out;
    }

    @Override
    public HaloMappingResponse createMapping(String domainId, String projectId, String resourceType, String resourceId, long haloClientId, String serviceClass, Boolean billable,
            Long haloSiteId, Long haloRecurringInvoiceId, String validFrom, String validTo, String note) {
        MappingRow row = new MappingRow().setHaloClientId(haloClientId).setHaloSiteId(haloSiteId).setHaloRecurringInvoiceId(haloRecurringInvoiceId).setNote(note);
        try {
            row.setServiceClass(ServiceClass.fromDb(StringUtils.defaultIfBlank(serviceClass, "customer")));
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterValueException("serviceclass must be customer, managed-service or internal");
        }
        row.setBillable(billable == null || billable);
        row.setValidFrom(validFrom == null ? Instant.now() : MappingImporter.parseInstant(validFrom));
        row.setValidTo(validTo == null ? null : MappingImporter.parseInstant(validTo));
        int subjects = (domainId != null ? 1 : 0) + (projectId != null ? 1 : 0) + (resourceId != null ? 1 : 0);
        if (subjects != 1) {
            throw new InvalidParameterValueException("Give exactly one of domainid, projectid or resourceid");
        }
        if (domainId != null) {
            DomainVO d = domainDao.findByUuid(domainId);
            if (d == null) {
                throw new InvalidParameterValueException("Unknown domain " + domainId);
            }
            row.setScope(Scope.DOMAIN).setDomainId(d.getId()).setDomainUuid(d.getUuid());
        } else if (projectId != null) {
            if (HaloDb.queryOne("SELECT id FROM cloud.projects WHERE uuid = ? AND removed IS NULL", projectId) == null) {
                throw new InvalidParameterValueException("Unknown project " + projectId);
            }
            row.setScope(Scope.PROJECT).setProjectUuid(projectId);
        } else {
            String type = StringUtils.defaultIfBlank(resourceType, "VirtualMachine");
            if (!"VirtualMachine".equals(type)) {
                throw new InvalidParameterValueException("Only VirtualMachine resource mappings are supported");
            }
            Row vm = HaloDb.queryOne("SELECT domain_id FROM cloud.vm_instance WHERE uuid = ? AND removed IS NULL", resourceId);
            if (vm == null) {
                throw new InvalidParameterValueException("Unknown virtual machine " + resourceId);
            }
            row.setScope(Scope.RESOURCE).setResourceType(type).setResourceUuid(resourceId).setDomainId(vm.lng("domain_id"));
        }
        MappingRow created = mappings.create(row, callerUserId());
        event(EVENT_MAPPING_CREATE, "Mapped " + (domainId != null ? "domain " + domainId : projectId != null ? "project " + projectId : "VM " + resourceId) + " to Halo client " + haloClientId);
        return toResponse(created, Instant.now());
    }

    @Override
    public HaloMappingResponse endMapping(String id, String endDate) {
        MappingRow ended = mappings.end(id, endDate == null ? Instant.now() : MappingImporter.parseInstant(endDate), callerUserId());
        event(EVENT_MAPPING_END, "Ended mapping " + id);
        return toResponse(ended, Instant.now());
    }

    @Override
    public HaloMappingResponse voidMapping(String id, String reason) {
        MappingRow v = mappings.voidRow(id, reason, callerUserId());
        event(EVENT_MAPPING_VOID, "Voided mapping " + id + ": " + reason);
        return toResponse(v, Instant.now());
    }

    @Override
    public HaloMappingImportResponse importMappings(String rowsJson, boolean dryRun) {
        MappingImporter importer = new MappingImporter(mappings, domainDao);
        List<MappingImporter.Outcome> plan = importer.plan(rowsJson);
        if (!dryRun) {
            importer.apply(plan, callerUserId());
            event(EVENT_MAPPING_IMPORT, "Imported HaloPSA customer mappings");
        }
        HaloMappingImportResponse r = new HaloMappingImportResponse();
        r.setDryRun(dryRun);
        r.setTotal(plan.size());
        int create = 0;
        int identical = 0;
        int conflict = 0;
        int noClient = 0;
        int notConfirmed = 0;
        List<HaloMappingImportRowResponse> rows = new ArrayList<>();
        for (MappingImporter.Outcome o : plan) {
            switch (o.outcome) {
                case MappingImporter.CREATE:
                    create++;
                    break;
                case MappingImporter.SKIP_IDENTICAL:
                    identical++;
                    break;
                case MappingImporter.SKIP_NO_CLIENT:
                    noClient++;
                    break;
                case MappingImporter.SKIP_NOT_CONFIRMED:
                    notConfirmed++;
                    break;
                default:
                    conflict++;
            }
            HaloMappingImportRowResponse x = new HaloMappingImportRowResponse();
            x.setIndex(o.index);
            x.setSubject(o.subject);
            x.setOutcome(o.outcome);
            x.setDetail(o.detail);
            rows.add(x);
        }
        r.setCreate(create);
        r.setSkipIdentical(identical);
        r.setConflict(conflict);
        r.setSkipNoClient(noClient);
        r.setSkipNotConfirmed(notConfirmed);
        r.setRows(rows);
        return r;
    }

    // ------------------------------------------------------------------ history, sync, outbox

    @Override
    public List<HaloHistoryResponse> listHistory(String resourceType, String resourceId, String feature) {
        if (StringUtils.isBlank(resourceType) || StringUtils.isBlank(resourceId)) {
            if (!isRootAdmin()) {
                throw new PermissionDeniedException("Give resourcetype and resourceid");
            }
        }
        if (!isRootAdmin()) {
            authorizeHistory(resourceType, resourceId);
        }
        StringBuilder sql = new StringBuilder("SELECT h.*, u.username AS username FROM cloud.halo_history h LEFT JOIN cloud.user u ON u.id = h.user_id WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (StringUtils.isNotBlank(resourceType)) {
            sql.append(" AND h.resource_type = ?");
            args.add(resourceType);
        }
        if (StringUtils.isNotBlank(resourceId)) {
            sql.append(" AND h.resource_uuid = ?");
            args.add(resourceId);
        }
        if (StringUtils.isNotBlank(feature)) {
            sql.append(" AND h.feature = ?");
            args.add(feature.toLowerCase());
        }
        sql.append(" ORDER BY h.id DESC LIMIT 1000");
        List<HaloHistoryResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), args.toArray())) {
            HaloHistoryResponse h = new HaloHistoryResponse();
            h.setTimestamp(date(r.instant("created")));
            h.setResourceType(r.str("resource_type"));
            h.setResourceId(r.str("resource_uuid"));
            h.setFeature(r.str("feature"));
            h.setType(r.str("event_type"));
            h.setDescription(r.str("description"));
            h.setUsername(r.str("username"));
            h.setOutboxId(r.lng("outbox_id"));
            out.add(h);
        }
        return out;
    }

    /** A non-root caller may read History only of a virtual machine they own (User) or that sits in their domain tree (Domain Admin). */
    private void authorizeHistory(String resourceType, String resourceId) {
        if (!"VirtualMachine".equals(resourceType)) {
            throw new PermissionDeniedException("Only a root admin can read this History");
        }
        Row vm = HaloDb.queryOne("SELECT account_id, domain_id FROM cloud.vm_instance WHERE uuid = ?", resourceId);
        Account a = caller();
        boolean ok = vm != null && (vm.lng("account_id", -1) == a.getId() || (accountManager.isDomainAdmin(a.getId())
                && (vm.lng("domain_id", -1) == a.getDomainId() || domainDao.isChildDomain(a.getDomainId(), vm.lng("domain_id", -1)))));
        if (!ok) {
            throw new PermissionDeniedException("You do not have access to that resource");
        }
    }

    @Override
    public List<HaloSyncStatusResponse> listSyncStatus() {
        Set<String> registered = new TreeSet<>(scheduler.streams());
        List<HaloSyncStatusResponse> out = new ArrayList<>();
        Set<String> seen = new TreeSet<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_sync_cursor ORDER BY stream")) {
            HaloSyncStatusResponse s = new HaloSyncStatusResponse();
            s.setId(r.str("stream"));
            s.setStream(r.str("stream"));
            s.setLastRun(date(r.instant("last_run")));
            s.setLastSuccess(date(r.instant("last_success")));
            s.setLastError(r.str("last_error"));
            s.setConsecutiveFailures(r.integer("consecutive_failures", 0));
            s.setCursor(r.str("cursor_value"));
            s.setRegistered(registered.contains(r.str("stream")));
            seen.add(r.str("stream"));
            out.add(s);
        }
        for (String st : registered) {
            if (!seen.contains(st)) {
                HaloSyncStatusResponse s = new HaloSyncStatusResponse();
                s.setId(st);
                s.setStream(st);
                s.setConsecutiveFailures(0);
                s.setRegistered(true);
                out.add(s);
            }
        }
        return out;
    }

    @Override
    public List<HaloOutboxResponse> listOutbox(String feature, String state, String naturalKey, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM cloud.halo_outbox WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (StringUtils.isNotBlank(feature)) {
            sql.append(" AND feature = ?");
            args.add(feature.toLowerCase());
        }
        if (StringUtils.isNotBlank(state)) {
            sql.append(" AND state = ?");
            args.add(state.toLowerCase());
        }
        if (StringUtils.isNotBlank(naturalKey)) {
            sql.append(" AND natural_key = ?");
            args.add(naturalKey);
        }
        sql.append(" ORDER BY id DESC LIMIT ").append(Math.max(1, Math.min(limit, 1000)));
        List<HaloOutboxResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), args.toArray())) {
            HaloOutboxResponse o = new HaloOutboxResponse();
            o.setId(r.str("uuid"));
            o.setFeature(r.str("feature"));
            o.setOperation(r.str("operation"));
            o.setNaturalKey(r.str("natural_key"));
            o.setMethod(r.str("method"));
            o.setPath(r.str("path"));
            o.setMode(r.str("mode"));
            o.setState(r.str("state"));
            o.setHttpStatus(r.get("http_status") == null ? null : r.integer("http_status", 0));
            o.setSummary(r.str("response_summary"));
            o.setHaloObjectType(r.str("halo_object_type"));
            o.setHaloObjectId(r.lng("halo_object_id"));
            o.setAttempts(r.integer("attempts", 0));
            o.setError(r.str("error"));
            o.setPayload(r.str("payload_json"));
            o.setCreated(date(r.instant("created")));
            o.setSent(date(r.instant("sent")));
            o.setVerified(date(r.instant("verified")));
            out.add(o);
        }
        return out;
    }

    @Override
    public boolean runSync(String stream) {
        boolean started = scheduler.runNow(stream);
        event(EVENT_SYNC_RUN, "Ran HaloPSA sync stream " + stream + (started ? "" : " (not started)"));
        return started;
    }

    // ------------------------------------------------------------------ plumbing

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(AddHaloProviderCmd.class);
        cmds.add(UpdateHaloProviderCmd.class);
        cmds.add(DeleteHaloProviderCmd.class);
        cmds.add(ListHaloProvidersCmd.class);
        cmds.add(TestHaloProviderCmd.class);
        cmds.add(ListHaloClientsCmd.class);
        cmds.add(ListHaloCustomerMappingsCmd.class);
        cmds.add(CreateHaloCustomerMappingCmd.class);
        cmds.add(EndHaloCustomerMappingCmd.class);
        cmds.add(VoidHaloCustomerMappingCmd.class);
        cmds.add(ImportHaloCustomerMappingsCmd.class);
        cmds.add(ListHaloHistoryCmd.class);
        cmds.add(ListHaloSyncStatusCmd.class);
        cmds.add(ListHaloOutboxCmd.class);
        cmds.add(RunHaloSyncCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return HaloPsaCoreService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {HaloConfig.WriteMode, HaloConfig.CallsPerMinute, HaloConfig.TimeoutSeconds, HaloConfig.PollSalesOrders, HaloConfig.PollTickets,
            HaloConfig.PollClients, HaloConfig.MetricsPort, HaloConfig.MetricsAllowed};
    }
}
