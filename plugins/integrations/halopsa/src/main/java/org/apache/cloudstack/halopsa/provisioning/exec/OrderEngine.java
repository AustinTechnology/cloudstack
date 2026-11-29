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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.JobStatus;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.Submitted;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway.VmInfo;
import org.apache.cloudstack.halopsa.provisioning.exec.StepRunner.Outcome;
import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.model.OrderLineRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderState;
import org.apache.cloudstack.halopsa.provisioning.plan.ApprovalRule;
import org.apache.cloudstack.halopsa.provisioning.plan.NeedsInput;
import org.apache.cloudstack.halopsa.provisioning.plan.OrderPlan;
import org.apache.cloudstack.halopsa.provisioning.plan.OrderPlanner;
import org.apache.cloudstack.halopsa.provisioning.plan.Overrides;
import org.apache.cloudstack.halopsa.provisioning.plan.PlanResult;
import org.apache.cloudstack.halopsa.provisioning.plan.PlanStep;
import org.apache.cloudstack.halopsa.provisioning.plan.PlannerConfig;
import org.apache.cloudstack.halopsa.provisioning.plan.QuoteView;
import org.apache.cloudstack.halopsa.provisioning.plan.SoView;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.BillingQuantities;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.SkuKey;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketRef;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The order state machine (DESIGN 9.3). {@link #poll()} reads Halo and creates, re-plans or cancels orders; {@link #approve} turns a plan into jobs;
 * {@link #advanceAll()} runs the jobs one step at a time; {@link #retryStep}, {@link #rollback} and {@link #cancel} are the administrator's controls.
 * All state lives in the {@link org.apache.cloudstack.halopsa.provisioning.store.OrderStore}, so a restart resumes from the store: a step is marked
 * running before it submits anything, and a resumed step first looks for the result it may already have produced.
 */
public class OrderEngine {
    private static final Logger LOG = LogManager.getLogger(OrderEngine.class);
    private static final int MAX_STEPS_PER_TICK = 60;
    private static final Map<String, String> INCLUDE_DETAILS = Collections.singletonMap("includedetails", "true");

    private final EngineDeps d;
    private final OrderPlanner planner;
    private final StepRunner runner;
    /** Sales orders read and found to have nothing to provision, keyed to the change stamp, so they are not re-read every cycle. */
    private final Map<Long, String> irrelevant = new ConcurrentHashMap<>();
    private final Set<String> attentionSeen = ConcurrentHashMap.newKeySet();
    private final Set<Long> goneRaised = ConcurrentHashMap.newKeySet();
    private volatile boolean firstCycleDone;

    public OrderEngine(EngineDeps d) {
        this.d = d;
        this.planner = new OrderPlanner(d.gw, d.mappings, d.clock);
        this.runner = new StepRunner(d);
    }

    public OrderPlanner planner() {
        return planner;
    }

    // ------------------------------------------------------------------ reading Halo

    SoView readSo(long soId) {
        JsonNode n = d.halo.getById("SalesOrder", soId, INCLUDE_DETAILS, CallClass.POLL);
        return n == null ? null : SoView.parse(n);
    }

    QuoteView readQuote(long quoteId) {
        JsonNode n = d.halo.getById("Quotation", quoteId, INCLUDE_DETAILS, CallClass.POLL);
        return n == null ? null : QuoteView.parse(n);
    }

    String clientName(long clientId) {
        try {
            JsonNode n = d.halo.getById("Client", clientId, null, CallClass.POLL);
            return n == null || !n.hasNonNull("name") ? null : n.get("name").asText();
        } catch (HaloApiException e) {
            LOG.debug("Could not read Halo client {}: {}", clientId, e.getMessage());
            return null;
        }
    }

    public Map<Long, CatalogItem> enabledCatalog() {
        Map<Long, CatalogItem> m = new HashMap<>();
        for (CatalogItem c : d.store.catalog()) {
            if (c.enabled) {
                m.put(c.haloItemId, c);
            }
        }
        return m;
    }

    public PlannerConfig plannerConfig() {
        PlannerConfig c = new PlannerConfig();
        EngineSettings s = d.settings;
        c.componentItems = s.componentItems();
        c.maxPerLine = s.maxPerLine();
        c.defaultParentDomainId = s.defaultParentDomainId();
        c.limitsHeadroomPercent = s.limitsHeadroomPercent();
        c.soStatusWriteback = s.soStatusWriteback();
        return c;
    }

    private PlannerConfig plannerConfig(long haloClientId) {
        PlannerConfig c = plannerConfig();
        BillingQuantities b = d.billing.get();
        if (b != null && !b.isDefault()) {
            try {
                for (Map.Entry<SkuKey, BigDecimal> e : b.currentQuantities(haloClientId).entrySet()) {
                    c.currentQuantities.merge(e.getKey().getHaloItemId(), e.getValue(), BigDecimal::add);
                }
            } catch (RuntimeException e) {
                LOG.debug("No billing quantities for client {}: {}", haloClientId, e.getMessage());
            }
        }
        return c;
    }

    /** The would-deploy plan for a sales order read from Halo, without touching any state (the dry-run tool and {@code validateonly}). */
    public PlanResult planFor(SoView so, Overrides ov) {
        return planner.plan(so, clientName(so.clientId), enabledCatalog(), ov == null ? new Overrides() : ov, plannerConfig(so.clientId));
    }

    /** Why the sales order is not approved yet, or {@code null}. */
    public String eligibility(SoView so) {
        ApprovalRule rule;
        try {
            rule = ApprovalRule.parse(d.settings.approvalRule());
        } catch (IllegalArgumentException e) {
            return "the approval rule is invalid: " + e.getMessage();
        }
        QuoteView q = rule.needsQuote() && so.quotationId > 0 ? readQuote(so.quotationId) : null;
        return rule.explain(so, q);
    }

    // ------------------------------------------------------------------ polling

    private static boolean changed(OrderRow o, SoView row) {
        return !Objects.equals(o.changeSeq, row.changeSeq) || !Objects.equals(o.lastUpdate, row.lastUpdate);
    }

    /** One pass of the {@code halo.salesorders} stream; returns a one-line summary for the cursor. */
    public String poll() {
        if (!d.halo.isConfigured()) {
            return "no provider";
        }
        Map<Long, CatalogItem> catalog = enabledCatalog();
        Map<Long, OrderRow> orders = new LinkedHashMap<>();
        for (OrderRow o : d.store.all()) {
            orders.put(o.soId, o);
        }
        boolean live = false;
        for (OrderRow o : orders.values()) {
            live |= !o.state.isTerminal();
        }
        if (catalog.isEmpty() && !live) {
            return "catalogue is empty";
        }
        PagedResult page = d.halo.page("SalesOrder", new LinkedHashMap<>(), "salesorders", 50, CallClass.POLL);
        Map<Long, SoView> rows = new LinkedHashMap<>();
        for (JsonNode n : page.getRows()) {
            SoView v = SoView.parse(n);
            rows.put(v.id, v);
        }
        int created = 0;
        int replanned = 0;
        int cancelled = 0;
        for (OrderRow o : orders.values()) {
            try {
                SoView row = rows.get(o.soId);
                if (o.state.isTerminal()) {
                    if (o.state == OrderState.COMPLETE && row != null && changed(o, row)) {
                        haloChanged(o, row);
                    }
                    continue;
                }
                if (row == null) {
                    if (!page.isIncomplete()) {
                        if (o.state.isPreApproval()) {
                            cancelInternal(o, "the sales order is gone from Halo", null);
                            cancelled++;
                        } else if (goneRaised.add(o.soId)) {
                            raiseEvent("order:" + o.soId + ":gone", "Sales order " + o.soId + " disappeared from Halo", "Order " + o.uuid + " is " + o.state + "; the running plan is not altered.");
                        }
                    }
                    continue;
                }
                if (o.state.isPreApproval()) {
                    if (row.isClosed()) {
                        cancelInternal(o, "the sales order was closed in Halo (status " + row.status + ")", null);
                        cancelled++;
                        continue;
                    }
                    SoView so = readSo(o.soId);
                    if (so == null) {
                        cancelInternal(o, "the sales order is gone from Halo", null);
                        cancelled++;
                        continue;
                    }
                    processPre(o, so);
                    replanned++;
                } else if (changed(o, row)) {
                    haloChanged(o, row);
                }
            } catch (HaloApiException e) {
                LOG.warn("Order {} (sales order {}): {}", o.uuid, o.soId, e.getMessage());
                throw e;
            }
        }
        if (!catalog.isEmpty()) {
            for (SoView row : rows.values()) {
                if (orders.containsKey(row.id) || row.isClosed()) {
                    continue;
                }
                String stamp = row.changeSeq + "|" + row.lastUpdate;
                if (stamp.equals(irrelevant.get(row.id))) {
                    continue;
                }
                SoView so = readSo(row.id);
                if (so == null) {
                    continue;
                }
                boolean any = false;
                for (SoView.Line l : so.lines) {
                    any |= l.itemId != null && catalog.containsKey(l.itemId);
                }
                if (!any) {
                    irrelevant.put(row.id, stamp);
                    continue;
                }
                OrderRow o = new OrderRow();
                o.soId = so.id;
                o.clientId = so.clientId;
                o.changeSeq = so.changeSeq;
                o.lastUpdate = so.lastUpdate;
                o.state = OrderState.DETECTED;
                o = d.store.create(o);
                d.hist(o, "Order", "Detected sales order " + so.id + " for Halo client " + so.clientId, null);
                created++;
                processPre(o, so);
            }
        }
        refreshMetrics();
        attentionAll();
        firstCycleDone = true;
        return "orders " + created + " new, " + replanned + " re-planned, " + cancelled + " cancelled";
    }

    /** A Halo-side change after approval: the running plan stays, an alert and a ticket note say so. */
    private void haloChanged(OrderRow o, SoView row) {
        d.store.saveChangeSeq(o.id, row.changeSeq, row.lastUpdate);
        String msg = "Sales order " + o.soId + " changed in Halo after approval (change_seq " + o.changeSeq + " to " + row.changeSeq + "); order " + o.uuid + " is " + o.state + " and its plan is not altered";
        d.hist(o, "Halo", msg, null);
        d.note(o, msg);
        raiseEvent("order:" + o.soId + ":change:" + row.changeSeq, "Sales order " + o.soId + " changed after approval", msg);
    }

    private void raiseEvent(String key, String subject, String body) {
        d.alerts.raiseOnTransition(key, HaloAlerts.State.OK, subject, body);
        d.alerts.raiseOnTransition(key, HaloAlerts.State.FAULT, subject, body);
    }

    private void processPre(OrderRow o, SoView so) {
        ApprovalRule rule;
        try {
            rule = ApprovalRule.parse(d.settings.approvalRule());
        } catch (IllegalArgumentException e) {
            waiting(o, so, null, "the approval rule is invalid: " + e.getMessage());
            return;
        }
        QuoteView q = rule.needsQuote() && so.quotationId > 0 ? readQuote(so.quotationId) : null;
        String why = rule.explain(so, q);
        if (why != null) {
            waiting(o, so, q, why);
            return;
        }
        plan(o, so, q);
    }

    private void touch(OrderRow o, SoView so, QuoteView q) {
        o.quoteId = q == null ? null : q.id;
        o.clientId = so.clientId;
        o.changeSeq = so.changeSeq;
        o.lastUpdate = so.lastUpdate;
    }

    private void waiting(OrderRow o, SoView so, QuoteView q, String why) {
        touch(o, so, q);
        o.planJson = null;
        o.needsInputJson = null;
        o.mappingId = null;
        o.statusNote = "Waiting for Halo approval: " + why;
        OrderState cur = o.state;
        if (!d.store.savePlan(o, cur)) {
            return;
        }
        if (cur != OrderState.WAITING_HALO_APPROVAL && d.store.transition(o.id, cur, OrderState.WAITING_HALO_APPROVAL, o.statusNote, null)) {
            o.state = OrderState.WAITING_HALO_APPROVAL;
            d.hist(o, "Order", o.statusNote, null);
        }
    }

    private static String summary(OrderPlan plan) {
        StringBuilder sb = new StringBuilder();
        for (PlanStep s : plan.steps) {
            if (!DeployJob.ENSURE_ASSET.equals(s.step) && !DeployJob.TICKET_NOTE.equals(s.step) && !DeployJob.SO_STATUS.equals(s.step)) {
                sb.append("- ").append(s.summary).append('\n');
            }
        }
        for (String w : plan.warnings) {
            sb.append("warning: ").append(w).append('\n');
        }
        return sb.toString().trim();
    }

    private void plan(OrderRow o, SoView so, QuoteView q) {
        PlanResult res = planner.plan(so, clientName(so.clientId), enabledCatalog(), Overrides.fromJson(o.overridesJson), plannerConfig(so.clientId));
        List<NeedsInput> needs = new ArrayList<>(res.needsInput);
        for (String p : res.plan.problems) {
            needs.add(new NeedsInput("validation", p));
        }
        String needsJson = needs.isEmpty() ? null : NeedsInput.toJson(needs);
        OrderPlan old = OrderPlan.fromJson(o.planJson);
        boolean changed = old == null || !old.fingerprint().equals(res.plan.fingerprint()) || !Objects.equals(o.needsInputJson, needsJson);
        touch(o, so, q);
        o.planJson = res.plan.toJson();
        o.needsInputJson = needsJson;
        o.mappingId = res.plan.client.mappingId;
        if (changed) {
            o.planRevision++;
        }
        OrderState cur = o.state;
        OrderState target = !needs.isEmpty() ? OrderState.NEEDS_INPUT : d.settings.requireApproval() ? OrderState.AWAITING_APPROVAL : OrderState.PLANNED;
        o.statusNote = needs.isEmpty() ? "Plan revision " + o.planRevision + " is ready" : "Needs input (revision " + o.planRevision + "): " + needs.get(0).field + (needs.size() > 1 ? " and " + (needs.size() - 1) + " more" : "");
        if (!d.store.savePlan(o, cur)) {
            return;
        }
        d.store.replaceLines(o.id, res.lines);
        boolean moved = moveVia(o, target);
        if (changed || moved) {
            d.hist(o, "Plan", o.statusNote + (needs.isEmpty() ? "\n" + summary(res.plan) : ""), null);
        }
        if (!needs.isEmpty()) {
            if (changed || moved) {
                ensureTicket(o, so, res.plan);
                StringBuilder sb = new StringBuilder("The order needs input before Austin Cloud can plan it:\n");
                for (NeedsInput n : needs) {
                    sb.append("- ").append(n.field).append(": ").append(n.reason).append('\n');
                }
                d.note(o, sb.toString().trim());
            }
            return;
        }
        if (target == OrderState.AWAITING_APPROVAL) {
            if (changed || moved) {
                ensureTicket(o, so, res.plan);
                d.note(o, "Plan revision " + o.planRevision + " is ready for approval in Austin Cloud:\n" + summary(res.plan));
            }
        } else if (d.settings.executionMode() == Mode.LIVE) {
            startExecution(o, null, "automatic (halopsa.provisioning.require.approval is false)");
        }
    }

    /** Moves the order to the target through PLANNED when no direct move exists; true when the state changed. */
    private boolean moveVia(OrderRow o, OrderState target) {
        OrderState cur = o.state;
        if (cur == target) {
            return false;
        }
        if (!cur.canMoveTo(target)) {
            if (!cur.canMoveTo(OrderState.PLANNED) || !d.store.transition(o.id, cur, OrderState.PLANNED, o.statusNote, null)) {
                return false;
            }
            o.state = OrderState.PLANNED;
            cur = OrderState.PLANNED;
            if (cur == target) {
                return true;
            }
        }
        if (d.store.transition(o.id, cur, target, o.statusNote, null)) {
            o.state = target;
            return true;
        }
        return false;
    }

    private void ensureTicket(OrderRow o, SoView so, OrderPlan plan) {
        if (o.ticketLinkId != null && o.ticketLinkId > 0) {
            return;
        }
        try {
            String details = "Austin Cloud order for Halo sales order " + so.id + (so.title == null ? "" : " (" + so.title + ")") + (so.ticketId > 0 ? ". Sales order ticket: " + so.ticketId : "")
                    + ". Order " + o.uuid + ".";
            TicketRef ref = d.tickets.get().openOrCorrelate(new TicketIntent("cs:order:" + so.id, so.clientId, "Austin Cloud order: sales order " + so.id, details, false, "order"));
            if (ref != null && ref.getLinkId() > 0) {
                o.ticketLinkId = ref.getLinkId();
                o.haloTicketId = ref.getHaloTicketId();
                d.store.saveTicket(o.id, o.ticketLinkId, o.haloTicketId);
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not open the order ticket for sales order {}: {}", so.id, e.getMessage());
        }
    }

    // ------------------------------------------------------------------ administrator controls

    public OrderRow need(String uuid) {
        OrderRow o = d.store.findByUuid(uuid);
        if (o == null) {
            throw new IllegalArgumentException("Unknown order " + uuid);
        }
        return o;
    }

    /** Stores administrator input and re-plans now. {@code expectedRevision} guards against a plan that changed under the caller. */
    public OrderRow updatePlan(String uuid, int expectedRevision, String overridesJson, Long userId) {
        OrderRow o = need(uuid);
        if (!o.state.isPreApproval()) {
            throw new IllegalStateException("Order " + uuid + " is " + o.state + ": the plan can only be changed before approval");
        }
        if (o.planRevision != expectedRevision) {
            throw new IllegalStateException("The plan is at revision " + o.planRevision + ", not " + expectedRevision + ": read it again first");
        }
        Overrides merged = Overrides.fromJson(o.overridesJson).merge(Overrides.fromJson(overridesJson));
        d.store.saveOverrides(o.id, merged.toJson());
        o.overridesJson = merged.toJson();
        d.hist(o, "Plan", "Plan input updated: " + StringUtils.abbreviate(overridesJson, 500), userId);
        d.event(EventSink.PLAN, "Updated the plan input of order " + o.uuid + " (sales order " + o.soId + ")", userId);
        SoView so = readSo(o.soId);
        if (so == null) {
            throw new IllegalStateException("Sales order " + o.soId + " is gone from Halo");
        }
        processPre(o, so);
        return d.store.findByUuid(uuid);
    }

    /**
     * Checks the order again against Halo and CloudStack right now and, in live mode, starts it. In any other mode, or with {@code validateOnly}, nothing is created.
     * A plan that differs from the one the administrator looked at is stored and refused so the change is reviewed.
     */
    public ApproveOutcome approve(String uuid, int expectedRevision, Long userId, boolean validateOnly) {
        OrderRow o = need(uuid);
        if (o.state != OrderState.AWAITING_APPROVAL && o.state != OrderState.PLANNED) {
            throw new IllegalStateException("Order " + uuid + " is " + o.state + ": only a planned order awaiting approval can be approved");
        }
        if (expectedRevision >= 0 && o.planRevision != expectedRevision) {
            throw new IllegalStateException("The plan is at revision " + o.planRevision + ", not " + expectedRevision + ": review it again first");
        }
        SoView so = readSo(o.soId);
        if (so == null || so.isClosed()) {
            cancelInternal(o, "the sales order is gone or closed in Halo", userId);
            throw new IllegalStateException("Sales order " + o.soId + " is closed or gone in Halo: the order was cancelled");
        }
        String why = eligibility(so);
        if (why != null) {
            processPre(o, so);
            throw new IllegalStateException("The sales order is not approved in Halo any more: " + why);
        }
        int before = o.planRevision;
        processPre(o, so);
        o = d.store.findByUuid(uuid);
        if (o.planRevision != before || !(o.state == OrderState.AWAITING_APPROVAL || o.state == OrderState.PLANNED)) {
            throw new IllegalStateException("The plan changed on the fresh check (now revision " + o.planRevision + ", " + o.state + "): review it again before approving");
        }
        OrderPlan plan = OrderPlan.fromJson(o.planJson);
        Mode mode = d.settings.executionMode();
        if (validateOnly || mode != Mode.LIVE) {
            String msg = "Validated " + plan.steps.size() + " steps against Halo and CloudStack: nothing was created ("
                    + (validateOnly ? "validateonly" : "halopsa.provisioning.mode is " + mode.name().toLowerCase()) + ")";
            d.hist(o, "Approval", msg, userId);
            return new ApproveOutcome(false, msg, plan);
        }
        startExecution(o, userId, "approved by an administrator");
        return new ApproveOutcome(true, "Approved: the deployment of " + plan.steps.size() + " steps has started", plan);
    }

    private void startExecution(OrderRow o, Long userId, String how) {
        OrderPlan plan = OrderPlan.fromJson(o.planJson);
        Map<Long, Long> lineIds = new HashMap<>();
        for (OrderLineRow l : d.store.lines(o.id)) {
            lineIds.put(l.haloLineId, l.id);
        }
        List<DeployJob> jobs = new ArrayList<>();
        for (PlanStep s : plan.steps) {
            DeployJob j = new DeployJob();
            j.seq = s.seq;
            j.step = s.step;
            j.naturalKey = s.naturalKey;
            j.orderLineId = s.lineId == null ? null : lineIds.get(s.lineId);
            StepRunner.putParams(j, new LinkedHashMap<>(s.params));
            jobs.add(j);
        }
        d.store.insertJobs(o.id, jobs);
        if (!d.store.transition(o.id, o.state, OrderState.APPROVED, "Approved (" + how + ")", null)) {
            throw new IllegalStateException("The order moved while it was being approved: read it again");
        }
        o.state = OrderState.APPROVED;
        d.store.saveApproval(o.id, userId, true);
        String msg = "Approved (" + how + "): " + jobs.size() + " steps, plan revision " + o.planRevision;
        d.hist(o, "Approval", msg, userId);
        d.event(EventSink.APPROVE, "Approved order " + o.uuid + " (sales order " + o.soId + "): " + summary(plan), userId);
        d.note(o, msg + "\n" + summary(plan));
    }

    public void cancel(String uuid, Long userId) {
        OrderRow o = need(uuid);
        if (!o.state.isPreApproval()) {
            throw new IllegalStateException("Order " + uuid + " is " + o.state + ": it can only be cancelled before execution (use rollback after a failure)");
        }
        cancelInternal(o, "cancelled by an administrator", userId);
    }

    private void cancelInternal(OrderRow o, String why, Long userId) {
        if (d.store.transition(o.id, o.state, OrderState.CANCELLED, why, null)) {
            o.state = OrderState.CANCELLED;
            d.hist(o, "Order", "Cancelled: " + why, userId);
            d.note(o, "The Austin Cloud order was cancelled: " + why);
            d.event(EventSink.CANCEL, "Cancelled order " + o.uuid + " (sales order " + o.soId + "): " + why, userId);
        }
    }

    /** FAILED to EXECUTING: the failed step is asked again. An async job that may still have finished is read before anything is submitted twice. */
    public void retryStep(String uuid, String jobUuid, Long userId) {
        OrderRow o = need(uuid);
        if (o.state != OrderState.FAILED) {
            throw new IllegalStateException("Order " + uuid + " is " + o.state + ": only a failed order can be retried");
        }
        List<DeployJob> jobs = d.store.jobs(o.id);
        DeployJob j = null;
        for (DeployJob x : jobs) {
            if (DeployJob.ROLLED_BACK.equals(x.state)) {
                throw new IllegalStateException("Order " + uuid + " was partly rolled back: finish the rollback instead of retrying");
            }
            if (DeployJob.FAILED.equals(x.state) && (jobUuid == null || jobUuid.equals(x.uuid)) && j == null) {
                j = x;
            }
        }
        if (j == null) {
            throw new IllegalStateException("Order " + uuid + " has no failed step" + (jobUuid == null ? "" : " " + jobUuid));
        }
        Map<String, Object> p = StepRunner.params(j);
        if (j.asyncJobId != null && (DeployJob.DEPLOY_VM.equals(j.step) || DeployJob.CREATE_NETWORK.equals(j.step))) {
            p.put(StepRunner.RETRY_FLAG, Boolean.TRUE);
            StepRunner.putParams(j, p);
        }
        j.state = DeployJob.PENDING;
        j.error = null;
        j.finished = null;
        d.store.saveJob(j);
        if (d.store.transition(o.id, OrderState.FAILED, OrderState.EXECUTING, "Retrying " + j.naturalKey, null)) {
            d.hist(o, "Retry", "Retrying step " + j.naturalKey + " (attempt " + (j.attempts + 1) + ")", userId);
            d.event(EventSink.RETRY, "Retried step " + j.naturalKey + " of order " + o.uuid, userId);
        }
    }

    /** FAILED to ROLLING_BACK: the executor then destroys only the VMs and networks this order's jobs created. */
    public void rollback(String uuid, Long userId) {
        OrderRow o = need(uuid);
        if (o.state != OrderState.FAILED) {
            throw new IllegalStateException("Order " + uuid + " is " + o.state + ": only a failed order can be rolled back");
        }
        if (d.store.transition(o.id, OrderState.FAILED, OrderState.ROLLING_BACK, "Rolling back", null)) {
            d.hist(o, "Rollback", "Rollback started: the order's VMs are destroyed (not expunged) and its empty networks removed; domains and accounts stay", userId);
            d.event(EventSink.ROLLBACK, "Started the rollback of order " + o.uuid + " (sales order " + o.soId + ")", userId);
            d.note(o, "Rollback of the Austin Cloud order started by an administrator");
        }
    }

    // ------------------------------------------------------------------ execution

    /** One executor tick: every active order advances by at most a bounded number of steps. Returns how many orders were looked at. */
    public int advanceAll() {
        int n = 0;
        for (OrderRow o : d.store.inStates(OrderState.APPROVED, OrderState.EXECUTING, OrderState.DEPLOYED, OrderState.WRITEBACK, OrderState.ROLLING_BACK)) {
            try {
                advance(o);
            } catch (RuntimeException e) {
                LOG.warn("Order {} could not advance: {}", o.uuid, e.toString());
            }
            n++;
        }
        refreshMetrics();
        attentionAll();
        return n;
    }

    private static DeployJob firstOpen(List<DeployJob> jobs) {
        for (DeployJob j : jobs) {
            if (!j.isDone()) {
                return j;
            }
        }
        return null;
    }

    public void advance(OrderRow o) {
        if (o.state == OrderState.APPROVED) {
            if (!d.store.transition(o.id, OrderState.APPROVED, OrderState.EXECUTING, "Deploying", null)) {
                return;
            }
            o.state = OrderState.EXECUTING;
        }
        if (o.state == OrderState.ROLLING_BACK) {
            rollbackStep(o);
            return;
        }
        OrderPlan plan = OrderPlan.fromJson(o.planJson);
        List<DeployJob> jobs = d.store.jobs(o.id);
        for (int i = 0; i < MAX_STEPS_PER_TICK; i++) {
            DeployJob next = firstOpen(jobs);
            if (next == null) {
                complete(o);
                return;
            }
            if (DeployJob.FAILED.equals(next.state)) {
                if (o.state != OrderState.FAILED) {
                    failOrder(o, next);
                }
                return;
            }
            if (next.isWriteback() && o.state == OrderState.EXECUTING) {
                step(o, OrderState.DEPLOYED, "All resources are deployed");
                d.hist(o, "Order", "All resources deployed; writing back to Halo", null);
            }
            if (o.state == OrderState.DEPLOYED) {
                step(o, OrderState.WRITEBACK, "Writing back to Halo");
            }
            Outcome out = runner.run(o, plan, jobs, next, null);
            if (out == Outcome.WAIT) {
                return;
            }
            if (out == Outcome.FAILED) {
                failOrder(o, next);
                return;
            }
        }
    }

    private boolean step(OrderRow o, OrderState to, String note) {
        if (d.store.transition(o.id, o.state, to, note, null)) {
            o.state = to;
            return true;
        }
        return false;
    }

    private void complete(OrderRow o) {
        if (o.state == OrderState.EXECUTING) {
            step(o, OrderState.DEPLOYED, "All resources are deployed");
        }
        if (o.state == OrderState.DEPLOYED) {
            step(o, OrderState.WRITEBACK, "Writing back to Halo");
        }
        if (o.state == OrderState.WRITEBACK && step(o, OrderState.COMPLETE, "Complete")) {
            d.hist(o, "Order", "Order complete", null);
            d.metrics.counter("halopsa_orders_completed_total", 1);
        }
    }

    private void failOrder(OrderRow o, DeployJob j) {
        String reason = "step " + j.naturalKey + " (" + j.step + "): " + j.error;
        if (d.store.transition(o.id, o.state, OrderState.FAILED, "Failed: " + reason, reason)) {
            o.state = OrderState.FAILED;
            o.failureReason = reason;
            d.hist(o, "Failure", reason, null);
            d.note(o, "The Austin Cloud deployment failed and is waiting for an administrator: " + reason);
        }
    }

    // ------------------------------------------------------------------ rollback

    private void rollbackStep(OrderRow o) {
        List<DeployJob> jobs = d.store.jobs(o.id);
        List<DeployJob> rev = new ArrayList<>(jobs);
        Collections.reverse(rev);
        for (DeployJob j : rev) {
            if (DeployJob.DEPLOY_VM.equals(j.step) && !DeployJob.ROLLED_BACK.equals(j.state)) {
                Outcome out = rollbackVm(o, j);
                if (out == Outcome.WAIT) {
                    return;
                }
                if (out == Outcome.FAILED) {
                    rollbackFailed(o, j);
                    return;
                }
            }
        }
        for (DeployJob j : rev) {
            if (DeployJob.CREATE_NETWORK.equals(j.step) && DeployJob.SUCCEEDED.equals(j.state) && j.resultUuid != null) {
                boolean gone = d.gw.deleteNetwork(j.resultUuid);
                if (!gone) {
                    j.error = "network " + j.resultUuid + " is still in use and was left";
                    d.store.saveJob(j);
                    rollbackFailed(o, j);
                    return;
                }
                j.state = DeployJob.ROLLED_BACK;
                j.finished = d.clock.instant();
                d.store.saveJob(j);
                d.event(EventSink.STEP, "Rollback of order " + o.uuid + " removed network " + j.resultUuid, null);
                d.hist(o, "Rollback", "Removed network " + j.resultUuid, null);
            }
        }
        if (d.store.transition(o.id, OrderState.ROLLING_BACK, OrderState.ROLLED_BACK, "Rolled back", null)) {
            d.hist(o, "Rollback", "Rolled back: the order's VMs are destroyed, domain and account were left", null);
            d.note(o, "The Austin Cloud order was rolled back");
        }
    }

    private void rollbackFailed(OrderRow o, DeployJob j) {
        String reason = "rollback of " + j.naturalKey + ": " + j.error;
        if (d.store.transition(o.id, OrderState.ROLLING_BACK, OrderState.FAILED, "Failed: " + reason, reason)) {
            d.hist(o, "Failure", reason, null);
        }
    }

    private Outcome rollbackVm(OrderRow o, DeployJob j) {
        Map<String, Object> p = StepRunner.params(j);
        if (p.containsKey(StepRunner.ROLLBACK_FLAG) && j.asyncJobId != null) {
            JobStatus st = d.gw.jobStatus(j.asyncJobId);
            switch (st.state) {
                case PENDING:
                    if (j.started != null && java.time.Duration.between(j.started, d.clock.instant()).getSeconds() > d.settings.jobTimeoutSeconds()) {
                        j.error = "destroy job " + j.asyncJobId + " is still pending after " + d.settings.jobTimeoutSeconds() + " s";
                        d.store.saveJob(j);
                        return Outcome.FAILED;
                    }
                    return Outcome.WAIT;
                case FAILED:
                    p.remove(StepRunner.ROLLBACK_FLAG);
                    StepRunner.putParams(j, p);
                    j.error = "destroy job " + j.asyncJobId + " failed: " + st.error;
                    d.store.saveJob(j);
                    return Outcome.FAILED;
                default:
                    return markRolledBack(o, j, "VM destroyed (not expunged)");
            }
        }
        Optional<VmInfo> vm = j.resultUuid != null ? d.gw.vmByUuid(j.resultUuid) : d.gw.findVmByOrderKey(j.naturalKey);
        if (!vm.isPresent() || vm.get().isGone()) {
            return markRolledBack(o, j, "no VM to remove");
        }
        Submitted s = d.gw.submitDestroyVm(vm.get());
        p.put(StepRunner.ROLLBACK_FLAG, Boolean.TRUE);
        StepRunner.putParams(j, p);
        j.asyncJobId = s.jobId;
        j.started = d.clock.instant();
        d.store.saveJob(j);
        d.event(EventSink.STEP, "Rollback of order " + o.uuid + " destroyed VM " + vm.get().name + " (" + vm.get().uuid + ", not expunged; job " + s.jobId + ")", null);
        d.hist(o, "Rollback", "Destroying VM " + vm.get().name + " (" + vm.get().uuid + ", not expunged; job " + s.jobId + ")", null);
        return Outcome.WAIT;
    }

    private Outcome markRolledBack(OrderRow o, DeployJob j, String note) {
        j.state = DeployJob.ROLLED_BACK;
        j.error = null;
        j.finished = d.clock.instant();
        d.store.saveJob(j);
        d.hist(o, "Rollback", note + " (" + j.naturalKey + ")", null);
        return Outcome.DONE;
    }

    // ------------------------------------------------------------------ reverse lifecycle (DESIGN 9.5)

    /**
     * Looks at the VMs of finished orders and records what changed since the last look (destroyed, stopped, scaled) as History on the order, and tells the assets
     * lane so the Halo asset follows. Billing follows its own run. Returns the number of changes seen.
     */
    public int lifecycleScan() {
        int changes = 0;
        for (OrderRow o : d.store.inStates(OrderState.COMPLETE, OrderState.WRITEBACK, OrderState.DEPLOYED, OrderState.FAILED)) {
            OrderPlan plan = null;
            for (DeployJob j : d.store.jobs(o.id)) {
                if (!DeployJob.DEPLOY_VM.equals(j.step) || !DeployJob.SUCCEEDED.equals(j.state) || j.resultUuid == null) {
                    continue;
                }
                Optional<VmInfo> vm = d.gw.vmByUuid(j.resultUuid);
                String now = vm.isPresent() ? (vm.get().removed ? "Expunged" : vm.get().state) + "|" + vm.get().serviceOfferingUuid + "|" + vm.get().cpu + "|" + vm.get().ramMb : "Missing|||";
                Map<String, Object> p = StepRunner.params(j);
                Object seen = p.get("_seen");
                if (seen == null) {
                    p.put("_seen", now);
                    StepRunner.putParams(j, p);
                    d.store.saveJob(j);
                    continue;
                }
                if (seen.equals(now)) {
                    continue;
                }
                String[] a = seen.toString().split("\\|", -1);
                String[] b = now.split("\\|", -1);
                StringBuilder what = new StringBuilder("VM " + p.get("name") + " (" + j.resultUuid + "): ");
                if (!a[0].equals(b[0])) {
                    what.append("state ").append(a[0]).append(" to ").append(b[0]).append(' ');
                }
                if (a.length > 3 && b.length > 3 && (!a[1].equals(b[1]) || !a[2].equals(b[2]) || !a[3].equals(b[3]))) {
                    what.append("size ").append(a[2]).append(" vCPU/").append(a[3]).append(" MB to ").append(b[2]).append(" vCPU/").append(b[3]).append(" MB ");
                }
                String text = what.toString().trim();
                d.hist(o, "Lifecycle", text, null);
                d.metrics.counter("halopsa_order_lifecycle_changes_total", 1);
                AssetLinks al = d.assets.get();
                if (al != null && !al.isDefault()) {
                    if (plan == null) {
                        plan = OrderPlan.fromJson(o.planJson);
                    }
                    al.markDirty(new ResourceRef("VirtualMachine", j.resultUuid, plan.client.domainId == null ? 0 : plan.client.domainId, plan.client.accountId == null ? 0 : plan.client.accountId), "order lifecycle: " + text);
                }
                p.put("_seen", now);
                StepRunner.putParams(j, p);
                d.store.saveJob(j);
                changes++;
            }
        }
        return changes;
    }

    // ------------------------------------------------------------------ metrics and alerts

    private void refreshMetrics() {
        Map<String, Long> counts = d.store.countByState();
        for (OrderState s : OrderState.values()) {
            d.metrics.gauge("halopsa_orders", counts.getOrDefault(s.db(), 0L), "state", s.name().toLowerCase());
        }
    }

    /** Raises a type 121 alert (transition only) for each order that needs an administrator: needs input, awaiting approval, failed; and its recovery. */
    private void attentionAll() {
        for (OrderRow o : d.store.all()) {
            String key = "order:" + o.soId + ":attention";
            HaloAlerts.State s = OrderState.NEEDS_ATTENTION.contains(o.state) ? HaloAlerts.State.FAULT : HaloAlerts.State.OK;
            if (attentionSeen.add(key) && firstCycleDone) {
                // an order first seen after start-up: record OK first so that a fault raises
                d.alerts.raiseOnTransition(key, HaloAlerts.State.OK, "Order " + o.soId, "");
            }
            String subject = "HaloPSA order " + o.soId + " is " + o.state.name().toLowerCase().replace('_', ' ');
            d.alerts.raiseOnTransition(key, s, subject, StringUtils.defaultString(o.failureReason, StringUtils.defaultString(o.statusNote)) + " (order " + o.uuid + ")");
        }
    }
}
