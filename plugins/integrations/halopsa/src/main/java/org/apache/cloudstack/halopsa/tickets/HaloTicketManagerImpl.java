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
package org.apache.cloudstack.halopsa.tickets;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.schema.SchemaInstaller;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.SyncScheduler;
import org.apache.cloudstack.halopsa.tickets.api.RuleSpec;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloAlertRuleResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloMaintenanceWindowResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloSignalResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketLinkResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketTypeResponse;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.portal.PortalService;
import org.apache.cloudstack.halopsa.tickets.store.RuleStore;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.utils.component.ManagerBase;

import org.apache.cloudstack.halopsa.tickets.api.command.AddHaloTicketReplyCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.CreateHaloAlertRuleCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.CreateHaloMaintenanceWindowCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.CreateHaloTicketCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.DeleteHaloAlertRuleCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.DeleteHaloMaintenanceWindowCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.ListHaloAlertRulesCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.ListHaloMaintenanceWindowsCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.ListHaloSignalsCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.ListHaloTicketLinksCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.ListHaloTicketTypesCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.ListHaloTicketsCmd;
import org.apache.cloudstack.halopsa.tickets.api.command.UpdateHaloAlertRuleCmd;

/**
 * HaloPSA tickets and alerting lane (DESIGN section 8). Owns the alert rules, maintenance windows, the two poll streams, the admin views and, through
 * {@link PortalService}, the customer portal. Everything is off until {@code halopsa.tickets.mode} is set, and nothing is sent unless it is {@code live}.
 */
public class HaloTicketManagerImpl extends ManagerBase implements HaloTicketService, Configurable {
    private static final Logger LOG = LogManager.getLogger(HaloTicketManagerImpl.class);

    @Inject
    private TicketsWiring wiring;
    @Inject
    private SyncScheduler scheduler;
    @Inject
    private PortalService portal;
    @Inject
    private HaloClient client;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        wiring.rules().seedIfEmpty();
        return true;
    }

    @Override
    public boolean start() {
        scheduler.register(TicketMonitor.ALERT_STREAM, () -> Duration.ofSeconds(TicketConfig.AlertTick.value() == null ? 60 : TicketConfig.AlertTick.value()), wiring.monitor()::alertTick);
        scheduler.register(TicketMonitor.POLL_STREAM, () -> Duration.ofSeconds(org.apache.cloudstack.halopsa.core.HaloConfig.PollTickets.value() == null ? 300
                : org.apache.cloudstack.halopsa.core.HaloConfig.PollTickets.value()), wiring.monitor()::pollOpen);
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(CallContext.current().getCallingUserId(), CallContext.current().getCallingAccount().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    // ------------------------------------------------------------------ alert rules

    private HaloAlertRuleResponse toResponse(Rule r, String compileError) {
        HaloAlertRuleResponse x = new HaloAlertRuleResponse();
        x.setId(r.getUuid());
        x.setName(r.getName());
        x.setPriorityOrder(r.getPriorityOrder());
        x.setSource(r.getSource());
        x.setMatchJson(r.getMatchJson());
        x.setClientResolution(r.getClientResolution().name().toLowerCase());
        x.setTicketTypeId(r.getTicketTypeId());
        x.setSlaId(r.getSlaId());
        x.setPriorityId(r.getPriorityId());
        x.setTeam(r.getTeam());
        x.setCustomerVisible(r.isCustomerVisible());
        x.setRecoveryJson(r.getRecoveryJson());
        x.setAutoResolve(r.isAutoResolve());
        x.setResolveStatusId(r.getResolveStatusId());
        x.setCorrelateWindow(r.getCorrelateWindowSeconds());
        x.setReoccurNoteInterval(r.getReoccurNoteIntervalSeconds());
        x.setEnabled(r.isEnabled());
        x.setNote(r.getNote());
        x.setCompileError(compileError);
        return x;
    }

    @Override
    public List<HaloAlertRuleResponse> listRules(String id) {
        List<HaloAlertRuleResponse> out = new ArrayList<>();
        for (Row row : HaloDb.query("SELECT * FROM cloud.halo_alert_rule WHERE removed IS NULL" + (id == null ? "" : " AND uuid = ?") + " ORDER BY priority_order, id", id == null ? new Object[0] : new Object[] {id})) {
            Rule r = RuleStore.toRule(row);
            String err = null;
            try {
                r.compile();
            } catch (IllegalArgumentException e) {
                err = e.getMessage();
            }
            out.add(toResponse(r, err));
        }
        return out;
    }

    private static Rule apply(Rule r, RuleSpec p) {
        if (p.name != null) {
            r.setName(p.name);
        }
        if (p.priorityOrder != null) {
            r.setPriorityOrder(p.priorityOrder);
        }
        if (p.source != null) {
            if (!p.source.matches("alert|event|vm_state|plugin")) {
                throw new InvalidParameterValueException("source must be alert, event, vm_state or plugin");
            }
            r.setSource(p.source);
        }
        if (p.matchJson != null) {
            r.setMatchJson(p.matchJson);
        }
        if (p.clientResolution != null) {
            try {
                r.setClientResolution(Rule.Resolution.valueOf(p.clientResolution.toUpperCase()));
            } catch (IllegalArgumentException e) {
                throw new InvalidParameterValueException("clientresolution must be resource, domain or internal");
            }
        }
        if (p.ticketTypeId != null) {
            r.setTicketTypeId(p.ticketTypeId);
        }
        if (p.slaId != null) {
            r.setSlaId(p.slaId);
        }
        if (p.priorityId != null) {
            r.setPriorityId(p.priorityId);
        }
        if (p.team != null) {
            r.setTeam(p.team);
        }
        if (p.customerVisible != null) {
            r.setCustomerVisible(p.customerVisible);
        }
        if (p.recoveryJson != null) {
            r.setRecoveryJson(p.recoveryJson);
        }
        if (p.autoResolve != null) {
            r.setAutoResolve(p.autoResolve);
        }
        if (p.resolveStatusId != null) {
            r.setResolveStatusId(p.resolveStatusId);
        }
        if (p.correlateWindow != null) {
            r.setCorrelateWindowSeconds(p.correlateWindow);
        }
        if (p.reoccurNoteInterval != null) {
            r.setReoccurNoteIntervalSeconds(p.reoccurNoteInterval);
        }
        if (p.enabled != null) {
            r.setEnabled(p.enabled);
        }
        if (p.note != null) {
            r.setNote(p.note);
        }
        return r;
    }

    /** A rule must compile, and its ticket type must exist in Halo (checked when Halo is reachable). */
    private void validate(Rule r) {
        try {
            r.compile();
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterValueException(e.getMessage());
        }
        if (client.isConfigured()) {
            try {
                if (client.getById("TicketType", r.getTicketTypeId(), null, CallClass.INTERACTIVE) == null) {
                    throw new InvalidParameterValueException("Halo has no ticket type " + r.getTicketTypeId());
                }
            } catch (HaloApiException e) {
                LOG.warn("Could not verify ticket type {} in Halo: {}", r.getTicketTypeId(), e.getMessage());
            }
        }
    }

    @Override
    public HaloAlertRuleResponse createRule(RuleSpec spec) {
        Rule r = apply(new Rule(), spec);
        validate(r);
        wiring.rules().insert(r);
        event(EVENT_RULE_CREATE, "Created HaloPSA alert rule " + r.getName());
        return toResponse(r, null);
    }

    @Override
    public HaloAlertRuleResponse updateRule(String id, RuleSpec spec) {
        RuleStore store = wiring.rules();
        Rule r = store.find(id);
        if (r == null) {
            throw new InvalidParameterValueException("Unknown alert rule");
        }
        apply(r, spec);
        validate(r);
        store.update(r);
        event(EVENT_RULE_UPDATE, "Updated HaloPSA alert rule " + r.getName());
        return toResponse(r, null);
    }

    @Override
    public void deleteRule(String id) {
        Rule r = wiring.rules().find(id);
        if (r == null) {
            throw new InvalidParameterValueException("Unknown alert rule");
        }
        wiring.rules().remove(r);
        event(EVENT_RULE_DELETE, "Removed HaloPSA alert rule " + r.getName());
    }

    // ------------------------------------------------------------------ maintenance windows

    private static final Map<String, String> SCOPE_TABLES = new java.util.HashMap<String, String>() {
        {
            put("zone", "data_center");
            put("pod", "host_pod_ref");
            put("cluster", "cluster");
            put("host", "host");
            put("domain", "domain");
            put("resource", "vm_instance");
        }
    };

    private static HaloMaintenanceWindowResponse toWindow(Row r, Instant now) {
        HaloMaintenanceWindowResponse w = new HaloMaintenanceWindowResponse();
        w.setId(r.str("uuid"));
        w.setScope(r.str("scope"));
        w.setScopeId(r.str("scope_uuid"));
        w.setStarts(date(r.instant("starts")));
        w.setEnds(date(r.instant("ends")));
        w.setReason(r.str("reason"));
        w.setActive(!r.instant("starts").isAfter(now) && r.instant("ends").isAfter(now));
        return w;
    }

    @Override
    public List<HaloMaintenanceWindowResponse> listWindows(String id, Boolean activeOnly) {
        Instant now = Instant.now();
        List<HaloMaintenanceWindowResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_maintenance_window WHERE removed IS NULL" + (id == null ? "" : " AND uuid = ?") + " ORDER BY starts DESC LIMIT 500", id == null ? new Object[0] : new Object[] {id})) {
            HaloMaintenanceWindowResponse w = toWindow(r, now);
            if (!Boolean.TRUE.equals(activeOnly) || Boolean.TRUE.equals(w.getActive())) {
                out.add(w);
            }
        }
        return out;
    }

    @Override
    public HaloMaintenanceWindowResponse createWindow(String scope, String scopeId, String starts, String ends, String reason) {
        String sc = StringUtils.defaultString(scope).toLowerCase();
        if (!sc.equals("global") && !SCOPE_TABLES.containsKey(sc)) {
            throw new InvalidParameterValueException("scope must be global, zone, pod, cluster, host, domain or resource");
        }
        if (!sc.equals("global")) {
            if (StringUtils.isBlank(scopeId)) {
                throw new InvalidParameterValueException("scopeid is required unless the scope is global");
            }
            Row exists = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud." + SCOPE_TABLES.get(sc) + " WHERE uuid = ?", scopeId);
            if (exists == null || exists.lng("n", 0) == 0) {
                throw new InvalidParameterValueException("No " + sc + " with that id");
            }
        }
        Instant from = starts == null ? Instant.now() : parse(starts);
        Instant to = parse(ends);
        if (!to.isAfter(from)) {
            throw new InvalidParameterValueException("ends must be after starts");
        }
        String uuid = UUID.randomUUID().toString();
        HaloDb.insert("INSERT INTO cloud.halo_maintenance_window (uuid, scope, scope_uuid, starts, ends, reason, created_by, created) VALUES (?,?,?,?,?,?,?,?)", uuid, sc,
                sc.equals("global") ? null : scopeId, from, to, StringUtils.abbreviate(reason, 512), CallContext.current().getCallingUserId(), Instant.now());
        event(EVENT_MAINTENANCE_CREATE, "Created HaloPSA maintenance window (" + sc + ")");
        return toWindow(HaloDb.queryOne("SELECT * FROM cloud.halo_maintenance_window WHERE uuid = ?", uuid), Instant.now());
    }

    private static Instant parse(String s) {
        try {
            return Instant.parse(s.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidParameterValueException("Not an ISO instant (for example 2026-12-01T02:00:00Z): " + s);
        }
    }

    @Override
    public void deleteWindow(String id) {
        if (HaloDb.update("UPDATE cloud.halo_maintenance_window SET removed = ? WHERE uuid = ? AND removed IS NULL", Instant.now(), id) == 0) {
            throw new InvalidParameterValueException("Unknown maintenance window");
        }
        event(EVENT_MAINTENANCE_DELETE, "Removed HaloPSA maintenance window");
    }

    // ------------------------------------------------------------------ links and signals

    @Override
    public List<HaloTicketLinkResponse> listLinks(String state, Long haloClientId, String resourceId, String origin) {
        StringBuilder sql = new StringBuilder("SELECT l.*, r.name AS rule_name FROM cloud.halo_ticket_link l LEFT JOIN cloud.halo_alert_rule r ON r.id = l.rule_id WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (StringUtils.isNotBlank(state)) {
            sql.append(" AND l.state = ?");
            args.add(state);
        }
        if (haloClientId != null) {
            sql.append(" AND l.halo_client_id = ?");
            args.add(haloClientId);
        }
        if (StringUtils.isNotBlank(resourceId)) {
            sql.append(" AND l.resource_uuid = ?");
            args.add(resourceId);
        }
        if (StringUtils.isNotBlank(origin)) {
            sql.append(" AND l.origin = ?");
            args.add(origin);
        }
        sql.append(" ORDER BY l.id DESC LIMIT 1000");
        List<HaloTicketLinkResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), args.toArray())) {
            HaloTicketLinkResponse x = new HaloTicketLinkResponse();
            x.setId(r.str("uuid"));
            x.setDedupeKey(r.str("dedupe_key"));
            x.setHaloTicketId(r.lng("halo_ticket_id"));
            x.setHaloClientId(r.lng("halo_client_id"));
            x.setRule(r.str("rule_name"));
            x.setOrigin(r.str("origin"));
            x.setResourceType(r.str("resource_type"));
            x.setResourceId(r.str("resource_uuid"));
            x.setCustomerVisible(r.bool("customer_visible"));
            x.setSummary(r.str("summary"));
            x.setState(r.str("state"));
            x.setOccurrenceCount(r.integer("occurrence_count", 1));
            x.setFirstSeen(date(r.instant("first_seen")));
            x.setLastSeen(date(r.instant("last_seen")));
            x.setResolved(date(r.instant("resolved")));
            out.add(x);
        }
        return out;
    }

    @Override
    public List<HaloSignalResponse> listSignals(String outcome, String dedupeKey) {
        StringBuilder sql = new StringBuilder("SELECT s.*, r.name AS rule_name FROM cloud.halo_signal s LEFT JOIN cloud.halo_alert_rule r ON r.id = s.rule_id WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (StringUtils.isNotBlank(outcome)) {
            sql.append(" AND s.outcome = ?");
            args.add(outcome);
        }
        if (StringUtils.isNotBlank(dedupeKey)) {
            sql.append(" AND s.dedupe_key = ?");
            args.add(dedupeKey);
        }
        sql.append(" ORDER BY s.id DESC LIMIT 1000");
        List<HaloSignalResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), args.toArray())) {
            HaloSignalResponse x = new HaloSignalResponse();
            x.setCreated(date(r.instant("created")));
            x.setSource(r.str("source"));
            x.setSourceId(r.str("source_id"));
            x.setName(r.str("name"));
            x.setSubject(r.str("subject"));
            x.setDedupeKey(r.str("dedupe_key"));
            x.setRule(r.str("rule_name"));
            x.setOutcome(r.str("outcome"));
            x.setDetail(r.str("detail"));
            out.add(x);
        }
        return out;
    }

    // ------------------------------------------------------------------ portal (delegated)

    @Override
    public List<HaloTicketResponse> listTickets(Long id, Long haloClientId, String state, String resourceId, String keyword) {
        return portal.list(id, haloClientId, state, resourceId, keyword);
    }

    @Override
    public List<HaloTicketTypeResponse> listTicketTypes() {
        return portal.types();
    }

    @Override
    public HaloTicketResponse createTicket(String summary, String details, long ticketTypeId, String resourceId, Long haloClientId) {
        HaloTicketResponse r = portal.create(summary, details, ticketTypeId, resourceId, haloClientId);
        event(EVENT_TICKET_CREATE, "Opened HaloPSA ticket " + r.getId());
        return r;
    }

    @Override
    public HaloTicketResponse addReply(long ticketId, String note, Boolean internal) {
        HaloTicketResponse r = portal.reply(ticketId, note, Boolean.TRUE.equals(internal));
        event(EVENT_TICKET_REPLY, "Replied to HaloPSA ticket " + ticketId);
        return r;
    }

    // ------------------------------------------------------------------ plumbing

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(AddHaloTicketReplyCmd.class);
        cmds.add(CreateHaloAlertRuleCmd.class);
        cmds.add(CreateHaloMaintenanceWindowCmd.class);
        cmds.add(CreateHaloTicketCmd.class);
        cmds.add(DeleteHaloAlertRuleCmd.class);
        cmds.add(DeleteHaloMaintenanceWindowCmd.class);
        cmds.add(ListHaloAlertRulesCmd.class);
        cmds.add(ListHaloMaintenanceWindowsCmd.class);
        cmds.add(ListHaloSignalsCmd.class);
        cmds.add(ListHaloTicketLinksCmd.class);
        cmds.add(ListHaloTicketTypesCmd.class);
        cmds.add(ListHaloTicketsCmd.class);
        cmds.add(UpdateHaloAlertRuleCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return HaloTicketService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {TicketConfig.Mode, TicketConfig.AlertTick, TicketConfig.MaxPerTick, TicketConfig.MaxPerClientHour, TicketConfig.StartupGrace, TicketConfig.InternalClient,
            TicketConfig.SourceId, TicketConfig.PortalEnabled, TicketConfig.PortalTicketTypes, TicketConfig.PortalVisibleTypes, TicketConfig.ReplyOutcome};
    }
}
