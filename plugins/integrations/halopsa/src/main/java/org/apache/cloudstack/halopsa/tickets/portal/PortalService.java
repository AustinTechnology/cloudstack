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
package org.apache.cloudstack.halopsa.tickets.portal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.tickets.TicketConfig;
import org.apache.cloudstack.halopsa.tickets.TicketsWiring;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketActionResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketTypeResponse;
import org.apache.cloudstack.halopsa.tickets.halo.HaloTicketOps;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.store.LinkStoreJdbc;
import org.apache.commons.lang3.StringEscapeUtils;
import org.apache.commons.lang3.StringUtils;

import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.exception.PermissionDeniedException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The customer side (DESIGN sections 3.3 and 8.6). Scope comes only from the caller's domain through the dated mapping; every ticket read from Halo
 * is re-checked against that scope, never trusting the id the caller passed. Internal (hidden-from-user) actions are returned to root admins only.
 */
public class PortalService {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long CACHE_MS = 30_000L;
    private static final int PER_QUERY = 50;
    private static final int LINKED_LIMIT = 25;

    @Inject
    private TicketsWiring wiring;
    @Inject
    private CustomerMappingService mapping;
    @Inject
    private HaloClient client;
    @Inject
    private FeatureModes modes;
    @Inject
    private AccountManager accountManager;
    @Inject
    private DomainDao domainDao;
    @Inject
    private HistoryService history;
    @Inject
    private List<AssetLinks> assets;

    private final Map<Long, Object[]> cache = new ConcurrentHashMap<>();

    /** Who is asking and which Halo clients they may see. */
    static class Scope {
        boolean root;
        boolean domainAdmin;
        long userId;
        long accountId;
        long domainId;
        String username;
        Set<Long> clients = new HashSet<>();
        Map<Long, Long> haloUsers = new HashMap<>();
    }

    // ------------------------------------------------------------------ scope

    Scope scopeFor(Long requestedClient) {
        Account a = CallContext.current().getCallingAccount();
        Scope s = new Scope();
        s.accountId = a.getId();
        s.domainId = a.getDomainId();
        s.userId = CallContext.current().getCallingUserId();
        s.username = CallContext.current().getCallingUser().getUsername();
        s.root = accountManager.isRootAdmin(a.getId());
        s.domainAdmin = !s.root && accountManager.isDomainAdmin(a.getId());
        if (s.root) {
            if (requestedClient != null) {
                s.clients.add(requestedClient);
            }
            return s;
        }
        if (!Boolean.TRUE.equals(TicketConfig.PortalEnabled.valueIn(a.getDomainId()))) {
            throw new PermissionDeniedException("The HaloPSA ticket portal is not enabled for your domain");
        }
        Set<Long> allowed = mapping.clientsForDomain(a.getDomainId(), Instant.now());
        if (requestedClient != null) {
            if (!allowed.contains(requestedClient)) {
                throw new PermissionDeniedException("That Halo client is not linked to your domain");
            }
            s.clients.add(requestedClient);
        } else {
            s.clients.addAll(allowed);
        }
        return s;
    }

    private Long haloUser(Scope s, long clientId) {
        if (s.root || s.domainAdmin) {
            return null;
        }
        Long v = s.haloUsers.computeIfAbsent(clientId, c -> new HaloUserLinks(client).find(s.userId, c).orElse(-1L));
        return v <= 0 ? null : v;
    }

    private void authorizeVm(Scope s, String vmUuid) {
        Row vm = HaloDb.queryOne("SELECT account_id, domain_id FROM cloud.vm_instance WHERE uuid = ? AND removed IS NULL", vmUuid);
        boolean ok = vm != null && (s.root || vm.lng("account_id", -1) == s.accountId
                || (s.domainAdmin && (vm.lng("domain_id", -1) == s.domainId || domainDao.isChildDomain(s.domainId, vm.lng("domain_id", -1)))));
        if (!ok) {
            throw new PermissionDeniedException("You do not have access to that virtual machine");
        }
    }

    // ------------------------------------------------------------------ reads

    private JsonNode ticket(long id) {
        Object[] c = cache.get(id);
        long now = System.currentTimeMillis();
        if (c != null && now - (Long) c[0] < CACHE_MS) {
            return (JsonNode) c[1];
        }
        Map<String, String> p = new HashMap<>();
        p.put("includedetails", "true");
        JsonNode t = client.getById("Tickets", id, p, CallClass.INTERACTIVE);
        if (t != null) {
            if (cache.size() > 500) {
                cache.clear();
            }
            cache.put(id, new Object[] {now, t});
        }
        return t;
    }

    /** Is the ticket one this caller may see: in the client scope, and by role either a visible type or alert ticket (Domain Admin), or their own (User). */
    boolean visible(Scope s, JsonNode t, Link link) {
        Long client = HaloJson.idOrNull(t, "client_id");
        if (s.root) {
            return client != null && (s.clients.isEmpty() || s.clients.contains(client));
        }
        if (client == null || !s.clients.contains(client)) {
            return false;
        }
        Long type = HaloJson.idOrNull(t, "tickettype_id");
        boolean typeOk = type != null && TicketConfig.ids(TicketConfig.PortalVisibleTypes.value()).contains(type);
        boolean linkOk = link != null && (link.isCustomerVisible() || "portal".equals(link.getOrigin()));
        if (s.domainAdmin) {
            return typeOk || linkOk;
        }
        Long mine = haloUser(s, client);
        boolean own = mine != null && mine.equals(HaloJson.idOrNull(t, "user_id"));
        boolean linkedToMine = linkOk && link.getResourceUuid() != null && ownsVm(s, link.getResourceUuid());
        boolean createdByMe = linkOk && link.getId() > 0 && createdBy(link.getId(), s.userId);
        return (own && typeOk) || linkedToMine || createdByMe;
    }

    private static boolean ownsVm(Scope s, String vmUuid) {
        Row vm = HaloDb.queryOne("SELECT account_id FROM cloud.vm_instance WHERE uuid = ? AND removed IS NULL", vmUuid);
        return vm != null && vm.lng("account_id", -1) == s.accountId;
    }

    private static boolean createdBy(long linkId, long userId) {
        Row r = HaloDb.queryOne("SELECT created_by_user_id FROM cloud.halo_ticket_link WHERE id = ?", linkId);
        return r != null && r.lng("created_by_user_id") != null && r.lng("created_by_user_id", -1) == userId;
    }

    private static Link linkOf(long ticketId) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_ticket_link WHERE halo_ticket_id = ? ORDER BY id DESC LIMIT 1", ticketId);
        return r == null ? null : LinkStoreJdbc.toLink(r);
    }

    public List<HaloTicketResponse> list(Long id, Long clientId, String state, String resourceId, String keyword) {
        Scope s = scopeFor(clientId);
        if (id != null) {
            return Collections.singletonList(detail(s, id));
        }
        if (s.root && clientId == null && StringUtils.isBlank(resourceId)) {
            throw new InvalidParameterValueException("Give haloclientid (or resourceid): Halo holds too many tickets to list without a client");
        }
        String st = StringUtils.defaultIfBlank(state, "open").toLowerCase();
        if (!st.equals("open") && !st.equals("closed") && !st.equals("all")) {
            throw new InvalidParameterValueException("state must be open, closed or all");
        }
        if (s.clients.isEmpty() && !s.root) {
            return Collections.emptyList();
        }
        if (StringUtils.isNotBlank(resourceId)) {
            authorizeVm(s, resourceId);
        }
        Map<Long, JsonNode> found = new LinkedHashMap<>();
        if (StringUtils.isBlank(resourceId)) {
            for (long c : s.clients) {
                for (long type : TicketConfig.ids(TicketConfig.PortalVisibleTypes.value())) {
                    query(found, s, c, type, st);
                }
            }
        } else {
            assetTickets(found, s, resourceId, st);
        }
        linked(found, s, resourceId, st);
        List<HaloTicketResponse> out = new ArrayList<>();
        for (JsonNode t : found.values()) {
            Link l = linkOf(t.path("id").asLong());
            if (!visible(s, t, l)) {
                continue;
            }
            if (StringUtils.isNotBlank(keyword) && !StringUtils.containsIgnoreCase(HaloJson.text(t, "summary"), keyword.trim())) {
                continue;
            }
            out.add(toResponse(t, l, null));
        }
        out.sort(Comparator.comparing((HaloTicketResponse r) -> r.getCreated() == null ? new Date(0) : r.getCreated()).reversed());
        return out;
    }

    private void query(Map<Long, JsonNode> into, Scope s, long haloClient, long type, String state) {
        Map<String, String> p = new HashMap<>();
        p.put("client_id", Long.toString(haloClient));
        p.put("requesttype_id", Long.toString(type));
        p.put("pageinate", "true");
        p.put("page_no", "1");
        p.put("page_size", Integer.toString(PER_QUERY));
        p.put("order", "dateoccurred");
        p.put("orderdesc", "true");
        p.put("includestatus", "true");
        p.put("includetickettype", "true");
        stateParams(p, state);
        if (!s.root && !s.domainAdmin) {
            Long mine = haloUser(s, haloClient);
            if (mine == null) {
                return;
            }
            p.put("user_id", Long.toString(mine));
        }
        add(into, client.get("Tickets", p, CallClass.INTERACTIVE));
    }

    private static void stateParams(Map<String, String> p, String state) {
        if ("open".equals(state)) {
            p.put("open_only", "true");
        } else if ("closed".equals(state)) {
            p.put("closed_only", "true");
        }
    }

    private void assetTickets(Map<Long, JsonNode> into, Scope s, String vmUuid, String state) {
        Row vm = HaloDb.queryOne("SELECT domain_id, account_id FROM cloud.vm_instance WHERE uuid = ?", vmUuid);
        if (vm == null) {
            return;
        }
        for (AssetLinks a : assets) {
            if (a.isDefault()) {
                continue;
            }
            a.haloAssetId(new ResourceRef("VirtualMachine", vmUuid, vm.lng("domain_id", 0), vm.lng("account_id", 0))).ifPresent(asset -> {
                Map<String, String> p = new HashMap<>();
                p.put("asset_id", Long.toString(asset));
                p.put("pageinate", "true");
                p.put("page_no", "1");
                p.put("page_size", Integer.toString(PER_QUERY));
                p.put("includestatus", "true");
                stateParams(p, state);
                add(into, client.get("Tickets", p, CallClass.INTERACTIVE));
            });
        }
    }

    /** CloudStack-raised and portal tickets the caller may see (links), newest first; fetched by id and merged. */
    private void linked(Map<Long, JsonNode> into, Scope s, String resourceId, String state) {
        if (s.clients.isEmpty() && !s.root) {
            return;
        }
        StringBuilder in = new StringBuilder();
        List<Object> args = new ArrayList<>();
        for (long c : s.clients) {
            in.append(in.length() == 0 ? "?" : ",?");
            args.add(c);
        }
        String sql = "SELECT * FROM cloud.halo_ticket_link WHERE halo_ticket_id IS NOT NULL" + (in.length() == 0 ? "" : " AND halo_client_id IN (" + in + ")");
        if (!s.root) {
            sql += " AND (customer_visible = 1 OR origin = 'portal')";
        }
        if (StringUtils.isNotBlank(resourceId)) {
            sql += " AND resource_uuid = ?";
            args.add(resourceId);
        }
        sql += " ORDER BY id DESC LIMIT " + LINKED_LIMIT;
        for (Row r : HaloDb.query(sql, args.toArray())) {
            long tid = r.lng("halo_ticket_id", 0);
            if (into.containsKey(tid)) {
                continue;
            }
            JsonNode t = ticket(tid);
            if (t == null) {
                continue;
            }
            boolean closed = HaloTicketOps.isClosed(t);
            if (("open".equals(state) && closed) || ("closed".equals(state) && !closed)) {
                continue;
            }
            into.put(tid, t);
        }
    }

    private static void add(Map<Long, JsonNode> into, JsonNode page) {
        JsonNode rows = page == null ? null : page.isArray() ? page : page.get("tickets");
        if (rows != null) {
            for (JsonNode t : rows) {
                if (t.hasNonNull("id")) {
                    into.putIfAbsent(t.get("id").asLong(), t);
                }
            }
        }
    }

    private HaloTicketResponse detail(Scope s, long id) {
        JsonNode t = ticket(id);
        if (t == null) {
            throw new InvalidParameterValueException("Unknown ticket");
        }
        Long c = HaloJson.idOrNull(t, "client_id");
        if (s.root && c != null) {
            s.clients.add(c);
        }
        Link l = linkOf(id);
        if (!visible(s, t, l)) {
            throw new InvalidParameterValueException("Unknown ticket");
        }
        List<HaloTicketActionResponse> acts = visibleActions(HaloTicketOps.actions(client, id, CallClass.INTERACTIVE), s.root);
        HaloTicketResponse r = toResponse(t, l, acts);
        r.setDetails(plain(HaloJson.text(t, "details")));
        return r;
    }

    /** Internal (hidden-from-user) actions are returned to root admins only; Halo's {@code who} is the display name shown. */
    static List<HaloTicketActionResponse> visibleActions(List<JsonNode> actions, boolean root) {
        List<HaloTicketActionResponse> acts = new ArrayList<>();
        for (JsonNode a : actions) {
            boolean hidden = a.path("hiddenfromuser").asBoolean(false);
            if (hidden && !root) {
                continue;
            }
            HaloTicketActionResponse r = new HaloTicketActionResponse();
            r.setWho(HaloJson.text(a, "who"));
            r.setNote(plain(HaloJson.text(a, "note")));
            r.setWhen(date(HaloJson.parseDate(HaloJson.text(a, "datetime"))));
            r.setOutcome(HaloJson.text(a, "outcome"));
            r.setHidden(hidden);
            acts.add(r);
        }
        return acts;
    }

    static String plain(String html) {
        if (html == null) {
            return null;
        }
        return StringEscapeUtils.unescapeHtml4(html.replaceAll("(?i)<br\\s*/?>|</p>|</div>", "\n").replaceAll("<[^>]+>", "")).replaceAll("[ \t]+", " ").trim();
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    static HaloTicketResponse toResponse(JsonNode t, Link l, List<HaloTicketActionResponse> actions) {
        HaloTicketResponse r = new HaloTicketResponse();
        r.setId(HaloJson.idOrNull(t, "id"));
        r.setSummary(HaloJson.text(t, "summary"));
        r.setStatus(StringUtils.defaultIfBlank(HaloJson.text(t, "status_name"), HaloJson.text(t, "statusname")));
        r.setStatusId(HaloJson.idOrNull(t, "status_id"));
        r.setOpen(!HaloTicketOps.isClosed(t));
        r.setTicketTypeId(HaloJson.idOrNull(t, "tickettype_id"));
        r.setTicketType(StringUtils.defaultIfBlank(HaloJson.text(t, "tickettype_name"), HaloJson.text(t, "tickettype")));
        r.setHaloClientId(HaloJson.idOrNull(t, "client_id"));
        r.setCreated(date(HaloJson.parseDate(HaloJson.text(t, "dateoccurred"))));
        r.setLastUpdate(date(HaloJson.parseDate(StringUtils.defaultIfBlank(HaloJson.text(t, "lastactiondate"), HaloJson.text(t, "last_update")))));
        if (l != null) {
            r.setResourceId(l.getResourceUuid());
            r.setOrigin(l.getOrigin());
        }
        r.setActions(actions);
        return r;
    }

    public List<HaloTicketTypeResponse> types() {
        scopeFor(null);
        Set<Long> allowed = TicketConfig.ids(TicketConfig.PortalTicketTypes.value());
        List<HaloTicketTypeResponse> out = new ArrayList<>();
        JsonNode all = client.get("TicketType", null, CallClass.INTERACTIVE);
        if (all != null && all.isArray()) {
            for (JsonNode n : all) {
                Long id = HaloJson.idOrNull(n, "id");
                if (id != null && allowed.contains(id)) {
                    HaloTicketTypeResponse r = new HaloTicketTypeResponse();
                    r.setId(id);
                    r.setName(HaloJson.text(n, "name"));
                    out.add(r);
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ writes

    private void requireLive() {
        if (modes.modeFor(Feature.TICKETS) != Mode.LIVE) {
            // a ServerApiException carries its text to the caller; a CloudRuntimeException would show as "Internal error executing command"
            throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Tickets cannot be sent to HaloPSA yet: the tickets feature is not live. Contact support another way.");
        }
    }

    public HaloTicketResponse create(String summary, String details, long typeId, String resourceId, Long clientId) {
        Scope s = scopeFor(clientId);
        requireLive();
        if (!TicketConfig.ids(TicketConfig.PortalTicketTypes.value()).contains(typeId)) {
            throw new InvalidParameterValueException("That ticket type cannot be opened from the portal");
        }
        if (StringUtils.isBlank(summary)) {
            throw new InvalidParameterValueException("A summary is required");
        }
        if (s.clients.isEmpty()) {
            throw new InvalidParameterValueException("Your domain is not linked to a HaloPSA client");
        }
        if (s.clients.size() > 1) {
            throw new InvalidParameterValueException("Your domain maps to more than one client: give haloclientid");
        }
        long haloClient = s.clients.iterator().next();
        Row vm = null;
        if (StringUtils.isNotBlank(resourceId)) {
            authorizeVm(s, resourceId);
            vm = HaloDb.queryOne("SELECT account_id, domain_id FROM cloud.vm_instance WHERE uuid = ?", resourceId);
            ResourceRef ref = new ResourceRef("VirtualMachine", resourceId, vm.lng("domain_id", 0), vm.lng("account_id", 0));
            if (!s.root && !mapping.resolve(ref, Instant.now()).map(r -> r.getHaloClientId() == haloClient).orElse(false)) {
                throw new PermissionDeniedException("That virtual machine does not belong to the selected client");
            }
        }
        Long halo = haloUser(s, haloClient);
        String email = HaloUserLinks.emailOf(s.userId);
        StringBuilder body = new StringBuilder();
        if (halo == null) {
            body.append("<p>Raised from Austin Cloud by ").append(StringEscapeUtils.escapeHtml4(s.username)).append(email == null ? "" : " (" + StringEscapeUtils.escapeHtml4(email) + ")").append("</p>");
        }
        body.append("<p>").append(StringEscapeUtils.escapeHtml4(StringUtils.defaultString(details)).replace("\n", "<br>")).append("</p>");
        String key = "cs:portal:" + UUID.randomUUID().toString().substring(0, 12);
        ObjectNode t = MAPPER.createObjectNode();
        t.put("client_id", haloClient);
        t.put("summary", StringUtils.abbreviate(summary.trim(), 100));
        t.put("details", body.toString());
        t.put("tickettype_id", typeId);
        t.put("source", TicketConfig.SourceId.value() == null ? 1 : TicketConfig.SourceId.value());
        t.put("third_party_id_string", key);
        if (halo != null) {
            t.put("user_id", halo);
        }
        if (vm != null) {
            for (AssetLinks a : assets) {
                if (!a.isDefault()) {
                    a.haloAssetId(new ResourceRef("VirtualMachine", resourceId, vm.lng("domain_id", 0), vm.lng("account_id", 0))).ifPresent(id -> t.putArray("assets").addObject().put("id", id));
                    break;
                }
            }
        }
        HaloWriteResult r = wiring.ops().createTicket(key, t, summary, s.userId);
        if (!r.isSuccess() || r.getHaloObjectId() == null) {
            throw new CloudRuntimeException("HaloPSA did not confirm the ticket (" + r.getState() + "). It has not been recorded as sent.");
        }
        long linkId = HaloDb.insert("INSERT INTO cloud.halo_ticket_link (uuid, dedupe_key, halo_ticket_id, halo_client_id, origin, resource_type, resource_uuid, customer_visible, summary, state, occurrence_count, "
                + "first_seen, last_seen, created_by_user_id) VALUES (?,?,?,?,'portal',?,?,1,?,'open',1,?,?,?)", UUID.randomUUID().toString(), key, r.getHaloObjectId(), haloClient,
                vm == null ? null : "VirtualMachine", vm == null ? null : resourceId, StringUtils.abbreviate(summary, 255), Instant.now(), Instant.now(), s.userId);
        Link link = new Link().setId(linkId).setDedupeKey(key).setHaloTicketId(r.getHaloObjectId()).setResourceType(vm == null ? null : "VirtualMachine").setResourceUuid(vm == null ? null : resourceId);
        history.record("Ticket", Long.toString(r.getHaloObjectId()), Feature.TICKETS, "TicketCreated", "Opened from the portal by " + s.username, s.userId, r.getOutboxId() == 0 ? null : r.getOutboxId());
        if (link.getResourceUuid() != null) {
            history.record("VirtualMachine", resourceId, Feature.TICKETS, "TicketCreated", "Halo ticket " + r.getHaloObjectId() + " opened by " + s.username, s.userId, null);
        }
        return detail(s, r.getHaloObjectId());
    }

    public HaloTicketResponse reply(long ticketId, String note, boolean internal) {
        Scope s = scopeFor(null);
        requireLive();
        if (StringUtils.isBlank(note)) {
            throw new InvalidParameterValueException("A reply is required");
        }
        if (s.root) {
            JsonNode t0 = ticket(ticketId);
            Long c = t0 == null ? null : HaloJson.idOrNull(t0, "client_id");
            if (c == null) {
                throw new InvalidParameterValueException("Unknown ticket");
            }
            s.clients.add(c);
        }
        // Re-read the ticket and re-check the client before writing: the id the caller sent is never trusted.
        JsonNode t = client.getById("Tickets", ticketId, null, CallClass.INTERACTIVE);
        if (t == null || !visible(s, t, linkOf(ticketId))) {
            throw new InvalidParameterValueException("Unknown ticket");
        }
        cache.remove(ticketId);
        boolean hidden = s.root && internal;
        HaloWriteResult r = wiring.ops().addAction(ticketId, StringEscapeUtils.escapeHtml4(note).replace("\n", "<br>"), hidden, s.username + " (Austin Cloud portal)", null,
                StringUtils.trimToNull(TicketConfig.ReplyOutcome.value()), s.userId);
        if (!r.isSuccess()) {
            throw new CloudRuntimeException("HaloPSA did not confirm the reply (" + r.getState() + ")");
        }
        history.record("Ticket", Long.toString(ticketId), Feature.TICKETS, "TicketReply", (hidden ? "Internal note" : "Reply") + " added by " + s.username, s.userId, r.getOutboxId() == 0 ? null : r.getOutboxId());
        return detail(s, ticketId);
    }
}
