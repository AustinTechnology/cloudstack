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
package org.apache.cloudstack.halopsa.tickets.halo;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.Reconciler;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.CreateResult;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.ResolveResult;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.TicketOps;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The Halo side of the tickets lane. Every write is a {@link HaloWriteIntent} with a natural key and a reconciler, so dry-run, read-before-write,
 * readback and the never-blind-retry rule of DESIGN section 4 apply. Ticket create is looked up by {@code third_party_id_string}; a note carries a
 * {@code [cs:xxxxxxxx]} marker that the reconciler searches for.
 */
public class HaloTicketOps implements TicketOps {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final String WHO = "Austin Cloud";

    private final HaloWriter writer;
    private final HaloClient client;
    private final Supplier<List<AssetLinks>> assets;
    private final Supplier<Integer> sourceId;

    public HaloTicketOps(HaloWriter writer, HaloClient client, Supplier<List<AssetLinks>> assets, Supplier<Integer> sourceId) {
        this.writer = writer;
        this.client = client;
        this.assets = assets;
        this.sourceId = sourceId;
    }

    // ------------------------------------------------------------------ alert tickets

    @Override
    public CreateResult create(Rule rule, Target target, Signal s, String key, String summary, String details, boolean customerVisible) {
        ObjectNode t = MAPPER.createObjectNode();
        t.put("client_id", target.getClientId());
        if (target.getSiteId() != null) {
            t.put("site_id", target.getSiteId());
        }
        t.put("summary", StringUtils.abbreviate(summary, 100));
        t.put("details", details);
        t.put("tickettype_id", rule.getTicketTypeId());
        if (rule.getSlaId() != null) {
            t.put("sla_id", rule.getSlaId());
        }
        if (rule.getPriorityId() != null) {
            t.put("priority_id", rule.getPriorityId());
        }
        if (StringUtils.isNotBlank(rule.getTeam())) {
            t.put("team", rule.getTeam());
        }
        t.put("third_party_id_string", key);
        t.put("source", sourceId.get());
        Long asset = assetFor(s, target);
        if (asset != null) {
            t.putArray("assets").addObject().put("id", asset);
        }
        HaloWriteResult r = createTicket(key, t, summary, null);
        switch (r.getState()) {
            case verified:
            case no_change:
                return new CreateResult(CreateResult.Kind.CREATED, r.getHaloObjectId(), r.getMessage());
            case dry_run:
                return new CreateResult(CreateResult.Kind.DRY_RUN, r.getHaloObjectId(), r.getMessage());
            default:
                return new CreateResult(CreateResult.Kind.PENDING, null, r.getState() + ": " + r.getMessage());
        }
    }

    /** Looks up the Halo asset of the entity, only when its client matches the ticket's client (an asset of another client must never be linked). */
    private Long assetFor(Signal s, Target target) {
        if (s.getEntityUuid() == null || s.getDomainId() == null || !"vm".equals(s.getEntityType())) {
            return null;
        }
        for (AssetLinks a : assets.get()) {
            if (!a.isDefault()) {
                return a.haloAssetId(new ResourceRef("VirtualMachine", s.getEntityUuid(), s.getDomainId(), s.getAccountId() == null ? 0 : s.getAccountId())).orElse(null);
            }
        }
        return null;
    }

    /** POST /Tickets for the given natural key (also the portal's create). {@code userId} is the CloudStack user for the audit trail. */
    public HaloWriteResult createTicket(String key, ObjectNode ticket, String summary, Long userId) {
        ArrayNode body = MAPPER.createArrayNode().add(ticket);
        String naturalKey = "ticket:" + key;
        long clientId = ticket.path("client_id").asLong();
        HaloWriteIntent intent = new HaloWriteIntent(Feature.TICKETS, "ticket.create", naturalKey, "POST", "Tickets", body.toString(), new Reconciler() {
            @Override
            public Before before(HaloClient c) {
                Long existing = findOpenByKey(c, key);
                return existing == null ? new Before(Before.Action.CREATE, "would create ticket: " + summary, null) : new Before(Before.Action.NO_CHANGE, "ticket " + existing + " already exists for this key", existing);
            }

            @Override
            public After after(HaloClient c, JsonNode response) {
                Long id = HaloJson.idOrNull(response, "id");
                if (id == null) {
                    return new After(false, "Halo returned no ticket id", null);
                }
                JsonNode back = c.getById("Tickets", id, null, CallClass.WRITE);
                if (back == null) {
                    return new After(false, "ticket " + id + " not found on readback", id);
                }
                boolean ok = key.equals(HaloJson.text(back, "third_party_id_string")) && back.path("client_id").asLong() == clientId;
                return new After(ok, ok ? "" : "readback differs: third_party_id_string=" + HaloJson.text(back, "third_party_id_string") + " client_id=" + back.path("client_id").asText(), id);
            }
        }, "Ticket", null);
        return writer.submit(userId == null ? intent : intent.byUser(userId));
    }

    private static Long findOpenByKey(HaloClient c, String key) {
        Map<String, String> p = new HashMap<>();
        p.put("third_party_id_string", key);
        p.put("open_only", "true");
        PagedResult r = c.page("Tickets", p, "tickets", 10, CallClass.WRITE);
        for (JsonNode n : r.getRows()) {
            if (key.equals(HaloJson.text(n, "third_party_id_string"))) {
                return HaloJson.idOrNull(n, "id");
            }
        }
        if (r.isIncomplete()) {
            throw new HaloApiException(0, "the ticket lookup was incomplete");
        }
        return null;
    }

    // ------------------------------------------------------------------ notes and replies

    @Override
    public void addNote(Link link, String note, boolean visible) {
        if (link.getHaloTicketId() == null) {
            return;
        }
        addAction(link.getHaloTicketId(), note, !visible, WHO, null, null, null);
    }

    /**
     * POST /Actions. {@code newStatus} closes or moves the ticket. The note ends with a marker so that the pre-write read can tell whether this exact action
     * already exists (a POST is never retried blind).
     */
    public HaloWriteResult addAction(long ticketId, String note, boolean hidden, String who, Integer newStatus, String outcome, Long userId) {
        String marker = "[cs:" + UUID.randomUUID().toString().substring(0, 8) + "]";
        ObjectNode a = MAPPER.createObjectNode();
        a.put("ticket_id", ticketId);
        a.put("note", note + " " + marker);
        a.put("hiddenfromuser", hidden);
        a.put("who", who);
        if (StringUtils.isNotBlank(outcome)) {
            a.put("outcome", outcome);
        }
        if (newStatus != null) {
            a.put("new_status", newStatus);
        }
        HaloWriteIntent intent = new HaloWriteIntent(Feature.TICKETS, newStatus == null ? "action.create" : "ticket.resolve", "action:" + ticketId + ":" + marker, "POST", "Actions",
                MAPPER.createArrayNode().add(a).toString(), new Reconciler() {
                    @Override
                    public Before before(HaloClient c) {
                        return hasMarker(c, ticketId, marker) ? new Before(Before.Action.NO_CHANGE, "action already present", null) : new Before(Before.Action.CREATE, "would add an action to ticket " + ticketId, null);
                    }

                    @Override
                    public After after(HaloClient c, JsonNode response) {
                        boolean ok = hasMarker(c, ticketId, marker);
                        return new After(ok, ok ? "" : "action with marker " + marker + " not found on readback", HaloJson.idOrNull(response, "id"));
                    }
                }, "Action", null);
        return writer.submit(userId == null ? intent : intent.byUser(userId));
    }

    private static boolean hasMarker(HaloClient c, long ticketId, String marker) {
        for (JsonNode n : actions(c, ticketId, CallClass.WRITE)) {
            if (HaloJson.text(n, "note") != null && HaloJson.text(n, "note").contains(marker)) {
                return true;
            }
        }
        return false;
    }

    public static List<JsonNode> actions(HaloClient c, long ticketId, CallClass cc) {
        Map<String, String> p = new HashMap<>();
        p.put("ticket_id", Long.toString(ticketId));
        p.put("excludesys", "false");
        PagedResult r = c.page("Actions", p, "actions", 50, cc);
        if (r.isIncomplete()) {
            throw new HaloApiException(0, "the action list was incomplete");
        }
        return r.getRows();
    }

    // ------------------------------------------------------------------ auto-resolve

    @Override
    public ResolveResult resolve(Link link, Rule rule, String reason) {
        if (link.getHaloTicketId() == null) {
            // Nothing exists in Halo (dry-run, or an unconfirmed create): nothing to resolve.
            return ResolveResult.DRY_RUN;
        }
        long id = link.getHaloTicketId();
        try {
            JsonNode t = client.getById("Tickets", id, null, CallClass.WRITE);
            if (t == null || isClosed(t)) {
                return ResolveResult.CLOSED_IN_HALO;
            }
            if (!untouched(actions(client, id, CallClass.WRITE))) {
                HaloWriteResult n = addAction(id, "Recovered, left open because it has been worked on: " + reason, true, WHO, null, null, null);
                return n.isSuccess() ? ResolveResult.LEFT_OPEN_NOTED : ResolveResult.FAILED;
            }
            HaloWriteResult r = addAction(id, reason, true, WHO, rule.getResolveStatusId(), null, null);
            if (r.getState() == OutboxState.dry_run) {
                return ResolveResult.DRY_RUN;
            }
            return r.isSuccess() ? ResolveResult.RESOLVED : ResolveResult.FAILED;
        } catch (HaloApiException e) {
            return ResolveResult.FAILED;
        }
    }

    public static boolean isClosed(JsonNode ticket) {
        return HaloJson.parseDate(HaloJson.text(ticket, "dateclosed")) != null;
    }

    /**
     * True when every action is automatic: made by an application (not an agent or a customer), with no agent id. That is the "Opened" action Halo writes
     * on create plus our own notes; anything else means a person has looked at the ticket and it must stay open (DESIGN section 8.4, P9).
     */
    public static boolean untouched(List<JsonNode> actions) {
        for (JsonNode a : actions) {
            boolean byApp = StringUtils.isNotBlank(HaloJson.text(a, "actionby_application_id"));
            if (!byApp || a.path("who_agentid").asLong(0) > 0) {
                return false;
            }
        }
        return true;
    }

}
