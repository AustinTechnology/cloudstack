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
package org.apache.cloudstack.halopsa.billing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.billing.engine.Period;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.State;
import org.apache.cloudstack.halopsa.billing.engine.RiSnapshot;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.Reconciler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Applies an approved run (DESIGN 7.5 step 4): each open line is re-read, skipped as a conflict when someone changed it in Halo since the preview,
 * and otherwise written through the outbox as a set-by-id quantity change with a readback. In dry-run the writes are only recorded.
 * Only lines that are not yet final are touched, so a re-run never repeats a verified write.
 */
public class ApplyRunner {
    private static final Logger LOG = LogManager.getLogger(ApplyRunner.class);
    static final String INVOICE_PARAMS_DETAILS = "includedetails";

    private final HaloClient halo;
    private final HaloWriter writer;
    private final HistoryService history;
    private final HaloMetrics metrics;
    private final BillingMeterRegistry registry;

    public ApplyRunner(HaloClient halo, HaloWriter writer, HistoryService history, HaloMetrics metrics, BillingMeterRegistry registry) {
        this.halo = halo;
        this.writer = writer;
        this.history = history;
        this.metrics = metrics;
        this.registry = registry;
    }

    private JsonNode readInvoice(long id) {
        Map<String, String> p = new HashMap<>();
        p.put(INVOICE_PARAMS_DETAILS, "true");
        p.put("includelines", "true");
        return halo.getById("RecurringInvoice", id, p, CallClass.POLL);
    }

    /** Returns the final state of the run: {@code approved} after a dry-run pass, else {@code applied} or {@code partially_applied}. */
    public String apply(long runId, Mode mode, Long userId, String descriptionField) {
        Row run = BillingStore.run(runId);
        String uuid = run.str("uuid");
        Period period = Period.of(run.str("period"));
        List<Row> open = HaloDb.query("SELECT * FROM cloud.halo_billing_line WHERE run_id = ? AND line_kind IN ('quantity','metered','priced') AND state IN ('planned','dry_run','unknown') "
                + "ORDER BY halo_recurring_invoice_id, id", runId);
        Map<Long, RiSnapshot> invoices = new LinkedHashMap<>();
        try {
            for (Row l : open) {
                applyLine(l, run, period, mode, userId, descriptionField, invoices);
            }
        } catch (RuntimeException e) {
            LOG.warn("Apply of run {} stopped: {}", uuid, e.getMessage(), e);
            BillingStore.setRunState(runId, "partially_applied", "Apply stopped: " + e.getMessage());
            history.record("BillingRun", uuid, Feature.BILLING, "Billing", "Apply stopped: " + e.getMessage(), userId, null);
            return "partially_applied";
        }
        if (mode == Mode.DRYRUN) {
            BillingStore.setRunState(runId, "approved", null);
            history.record("BillingRun", uuid, Feature.BILLING, "Billing", "Dry-run apply recorded " + open.size() + " writes in the outbox; nothing was sent to Halo", userId, null);
            return "approved";
        }
        freezeExternal(runId, uuid, mode);
        long unresolved = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.halo_billing_line WHERE run_id = ? AND line_kind IN ('quantity','metered','priced') "
                + "AND state IN ('planned','conflict','late','rejected','unknown','dry_run','blocked')", runId).lng("n", 0);
        String end = unresolved == 0 ? "applied" : "partially_applied";
        HaloDb.update("UPDATE cloud.halo_billing_run SET state = ?, applied_by = ?, applied = ?, error = NULL WHERE id = ?", end, userId, Instant.now(), runId);
        history.record("BillingRun", uuid, Feature.BILLING, "Billing", "Apply finished: " + end + (unresolved > 0 ? ", " + unresolved + " lines need attention" : ""), userId, null);
        metrics.counter("halopsa_billing_runs_total", 1, "outcome", end);
        return end;
    }

    private void applyLine(Row l, Row run, Period period, Mode mode, Long userId, String descriptionField, Map<Long, RiSnapshot> invoices) {
        long lineRow = l.lng("id", 0);
        long ri = l.lng("halo_recurring_invoice_id", 0);
        long haloLine = l.lng("halo_line_id", 0);
        BigDecimal proposed = (BigDecimal) l.get("proposed_qty");
        BigDecimal atPreview = (BigDecimal) l.get("halo_qty_at_preview");
        RiSnapshot snap = invoices.get(ri);
        if (snap == null) {
            JsonNode n = readInvoice(ri);
            snap = n == null ? null : RiSnapshot.parse(n);
            if (snap != null) {
                invoices.put(ri, snap);
            }
        }
        RiSnapshot.Line cur = snap == null ? null : snap.line(haloLine);
        if (cur == null) {
            setLine(lineRow, State.REJECTED, null, "the line is no longer on the recurring invoice");
            return;
        }
        if ("priced".equals(l.str("line_kind"))) {
            applyPriced(l, run, mode, userId, descriptionField, snap, cur);
            return;
        }
        if (cur.getQty().compareTo(atPreview) != 0) {
            setLine(lineRow, State.CONFLICT, null, "Halo quantity is now " + cur.getQty().stripTrailingZeros().toPlainString() + ", not the " + atPreview.stripTrailingZeros().toPlainString()
                    + " seen at preview: edited in Halo, not overwritten");
            return;
        }
        if (l.str("source_key") != null) {
            // a quantity-only external line: the source's live guard applies as for a priced line; only the quantity is written below
            String why = liveRefusal(l.str("source_key"), mode);
            if (why != null) {
                setLine(lineRow, State.REJECTED, null, why);
                return;
            }
        }
        String desc = null;
        if ("metered".equals(l.str("line_kind"))) {
            desc = cur.getItemName() + " " + period.monthLabel() + " (avg GB)";
        }
        HaloWriteIntent intent = quantityIntent(ri, haloLine, run.str("uuid"), proposed, descriptionField, desc, cur, id -> readInvoice(id), userId);
        HaloWriteResult r = writer.submit(intent);
        State s = stateOf(r.getState());
        setLine(lineRow, s, r.getOutboxId() == 0 ? null : r.getOutboxId(), r.getMessage());
        if (s == State.APPLIED) {
            HaloDb.update("UPDATE cloud.halo_billing_line SET last_written_qty = proposed_qty WHERE id = ?", lineRow);
        }
    }

    /** The Halo write of a quantity line (also a quantity-only external line): only {@code qty_order}, never the price; the description only when given (metered). */
    static HaloWriteIntent quantityIntent(long ri, long haloLine, String runUuid, BigDecimal proposed, String descriptionField, String desc, RiSnapshot.Line before,
            java.util.function.LongFunction<JsonNode> readInvoice, Long userId) {
        String payload = BillingStore.linePayload(ri, haloLine, proposed, descriptionField, desc);
        return new HaloWriteIntent(Feature.BILLING, "RI_LINE_QTY", "riline:" + haloLine + ":" + runUuid, "POST", "RecurringInvoice", payload, new Reconciler() {
            @Override
            public Before before(HaloClient c) {
                if (before.getQty().compareTo(proposed) == 0) {
                    return new Before(Before.Action.NO_CHANGE, "quantity is already " + proposed.stripTrailingZeros().toPlainString(), null);
                }
                return new Before(Before.Action.UPDATE, "would change quantity " + before.getQty().stripTrailingZeros().toPlainString() + " to " + proposed.stripTrailingZeros().toPlainString(), null);
            }

            @Override
            public After after(HaloClient c, JsonNode response) {
                JsonNode n = readInvoice.apply(ri);
                RiSnapshot.Line now = n == null ? null : RiSnapshot.parse(n).line(haloLine);
                if (now == null) {
                    return new After(false, "the line cannot be read back", null);
                }
                return now.getQty().compareTo(proposed) == 0 ? new After(true, "", ri) : new After(false, "read back " + now.getQty().stripTrailingZeros().toPlainString()
                        + ", expected " + proposed.stripTrailingZeros().toPlainString(), null);
            }
        }, "RecurringInvoice", ri).byUser(userId);
    }

    /** A PRICED line: quantity, unit price and description are written together and all three are read back. */
    private void applyPriced(Row l, Row run, Mode mode, Long userId, String descriptionField, RiSnapshot snap, RiSnapshot.Line cur) {
        long lineRow = l.lng("id", 0);
        long ri = l.lng("halo_recurring_invoice_id", 0);
        long haloLine = l.lng("halo_line_id", 0);
        BigDecimal qtyAtPreview = (BigDecimal) l.get("halo_qty_at_preview");
        BigDecimal priceAtPreview = (BigDecimal) l.get("unit_price_seen");
        if (cur.getQty().compareTo(qtyAtPreview) != 0 || cur.getUnitPrice().compareTo(priceAtPreview) != 0) {
            setLine(lineRow, State.CONFLICT, null, "Halo is now at quantity " + plain(cur.getQty()) + ", unit price " + plain(cur.getUnitPrice()) + ", not the " + plain(qtyAtPreview) + " at "
                    + plain(priceAtPreview) + " seen at preview: edited in Halo, not overwritten");
            return;
        }
        String why = liveRefusal(l.str("source_key"), mode);
        if (why != null) {
            setLine(lineRow, State.REJECTED, null, why);
            return;
        }
        BigDecimal qty = (BigDecimal) l.get("proposed_qty");
        BigDecimal price = (BigDecimal) l.get("proposed_price");
        String desc = l.str("proposed_description");
        HaloWriteIntent intent = pricedIntent(ri, haloLine, run.str("uuid"), qty, price, descriptionField, desc, cur, id -> readInvoice(id), userId);
        HaloWriteResult r = writer.submit(intent);
        State s = stateOf(r.getState());
        setLine(lineRow, s, r.getOutboxId() == 0 ? null : r.getOutboxId(), r.getMessage());
        if (s == State.APPLIED) {
            HaloDb.update("UPDATE cloud.halo_billing_line SET last_written_qty = proposed_qty, last_written_price = proposed_price WHERE id = ?", lineRow);
        }
    }

    /** Why a LIVE write of this source's line is refused, or {@code null}. Dry-run never refuses: it only records. */
    String liveRefusal(String sourceKey, Mode mode) {
        if (mode != Mode.LIVE) {
            return null;
        }
        BillingMeterSource src = sourceOf(registry, sourceKey);
        if (src == null) {
            return "the source " + sourceKey + " is not registered: its lines are not written";
        }
        return src.liveAllowed() ? null : "the source " + sourceKey + " does not allow live billing yet (liveAllowed is false): its lines are not written";
    }

    static BillingMeterSource sourceOf(BillingMeterRegistry registry, String key) {
        if (registry == null || key == null) {
            return null;
        }
        for (BillingMeterSource s : registry.sources()) {
            if (key.equals(s.key())) {
                return s;
            }
        }
        return null;
    }

    /** The Halo write of a PRICED line, with the pre-write read and the read-back of quantity, price and (when its field is configured and readable) description. */
    static HaloWriteIntent pricedIntent(long ri, long haloLine, String runUuid, BigDecimal qty, BigDecimal price, String descriptionField, String description, RiSnapshot.Line before,
            java.util.function.LongFunction<JsonNode> readInvoice, Long userId) {
        String payload = BillingStore.linePayload(ri, haloLine, qty, price, descriptionField, description);
        final String field = descriptionField == null || descriptionField.isEmpty() || description == null ? null : descriptionField;
        return new HaloWriteIntent(Feature.BILLING, "RI_LINE_PRICED", "riline:" + haloLine + ":" + runUuid, "POST", "RecurringInvoice", payload, new Reconciler() {
            @Override
            public Before before(HaloClient c) {
                if (before.getQty().compareTo(qty) == 0 && before.getUnitPrice().compareTo(price) == 0) {
                    return new Before(Before.Action.NO_CHANGE, "quantity is already " + plain(qty) + " and unit price " + plain(price), null);
                }
                return new Before(Before.Action.UPDATE, "would change quantity " + plain(before.getQty()) + " to " + plain(qty) + " and unit price " + plain(before.getUnitPrice()) + " to " + plain(price), null);
            }

            @Override
            public After after(HaloClient c, JsonNode response) {
                JsonNode n = readInvoice.apply(ri);
                RiSnapshot.Line now = n == null ? null : RiSnapshot.parse(n).line(haloLine);
                if (now == null) {
                    return new After(false, "the line cannot be read back", null);
                }
                if (now.getQty().compareTo(qty) != 0) {
                    return new After(false, "read back quantity " + plain(now.getQty()) + ", expected " + plain(qty), null);
                }
                if (now.getUnitPrice().compareTo(price) != 0) {
                    return new After(false, "read back unit price " + plain(now.getUnitPrice()) + ", expected " + plain(price), null);
                }
                String got = field == null ? null : now.text(field);
                if (got != null && !got.equals(description)) {
                    return new After(false, "read back description '" + got + "', expected '" + description + "'", null);
                }
                return new After(true, "", ri);
            }
        }, "RecurringInvoice", ri).byUser(userId);
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    /** One client's lines of one source in one snapshot, as stored on the run. */
    static final class ExternalGroup {
        final long clientId;
        final String sourceKey;
        final String snapshotKey;
        final java.util.Set<Long> domainIds = new java.util.TreeSet<>();
        final List<Long> lineRows = new java.util.ArrayList<>();
        boolean allVerified = true;

        ExternalGroup(long clientId, String sourceKey, String snapshotKey) {
            this.clientId = clientId;
            this.sourceKey = sourceKey;
            this.snapshotKey = snapshotKey;
        }
    }

    /** What went wrong for the groups whose callback failed: group to reason. */
    static Map<ExternalGroup, String> callApplied(java.util.Collection<ExternalGroup> groups, Mode mode, BillingMeterRegistry registry, String runUuid) {
        Map<ExternalGroup, String> failed = new LinkedHashMap<>();
        if (mode != Mode.LIVE) {
            return failed;
        }
        for (ExternalGroup g : groups) {
            if (!g.allVerified || g.snapshotKey == null) {
                continue;
            }
            BillingMeterSource src = sourceOf(registry, g.sourceKey);
            if (src == null) {
                failed.put(g, "the source " + g.sourceKey + " is not registered: its snapshot " + g.snapshotKey + " was not frozen");
                continue;
            }
            try {
                src.applied(g.snapshotKey, runUuid, g.domainIds);
            } catch (RuntimeException e) {
                failed.put(g, "the source " + g.sourceKey + " refused to freeze snapshot " + g.snapshotKey + " (" + e.getMessage() + "): the lines are written; build a new preview");
            }
        }
        return failed;
    }

    /** After a live apply: for each client whose lines of a source all verified, tell the source which snapshot and domains were billed. */
    private void freezeExternal(long runId, String runUuid, Mode mode) {
        Map<String, ExternalGroup> groups = new LinkedHashMap<>();
        for (Row r : HaloDb.query("SELECT id, halo_client_id, source_key, snapshot_key, domain_ids, state FROM cloud.halo_billing_line WHERE run_id = ? AND line_kind IN ('quantity','priced') AND source_key IS NOT NULL ORDER BY id", runId)) {
            ExternalGroup g = groups.computeIfAbsent(r.lng("halo_client_id", 0) + "|" + r.str("source_key") + "|" + r.str("snapshot_key"),
                    k -> new ExternalGroup(r.lng("halo_client_id", 0), r.str("source_key"), r.str("snapshot_key")));
            g.lineRows.add(r.lng("id", 0));
            String ids = r.str("domain_ids");
            if (ids != null) {
                for (String d : ids.split(",")) {
                    g.domainIds.add(Long.parseLong(d.trim()));
                }
            }
            String st = r.str("state");
            if (!"applied".equals(st) && !"no_change".equals(st)) {
                g.allVerified = false;
            }
        }
        for (Map.Entry<ExternalGroup, String> f : callApplied(groups.values(), mode, registry, runUuid).entrySet()) {
            for (long line : f.getKey().lineRows) {
                setLine(line, State.CONFLICT, null, f.getValue());
            }
        }
    }

    static State stateOf(OutboxState o) {
        switch (o) {
            case verified:
                return State.APPLIED;
            case no_change:
                return State.NO_CHANGE;
            case dry_run:
                return State.DRY_RUN;
            case unknown:
                return State.UNKNOWN;
            case planned:
            case sent:
                return State.PLANNED;
            default:
                return State.REJECTED;
        }
    }

    private static void setLine(long id, State s, Long outboxId, String note) {
        HaloDb.update("UPDATE cloud.halo_billing_line SET state = ?, outbox_id = COALESCE(?, outbox_id), note = ? WHERE id = ?", s.db(), outboxId,
                note == null ? null : BillingStore.abbreviate(note, 1000), id);
    }
}
