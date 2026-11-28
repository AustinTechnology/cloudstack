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
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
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

    public ApplyRunner(HaloClient halo, HaloWriter writer, HistoryService history, HaloMetrics metrics) {
        this.halo = halo;
        this.writer = writer;
        this.history = history;
        this.metrics = metrics;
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
        List<Row> open = HaloDb.query("SELECT * FROM cloud.halo_billing_line WHERE run_id = ? AND line_kind IN ('quantity','metered') AND state IN ('planned','dry_run','unknown') "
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
        long unresolved = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.halo_billing_line WHERE run_id = ? AND line_kind IN ('quantity','metered') "
                + "AND state IN ('planned','conflict','late','rejected','unknown','dry_run')", runId).lng("n", 0);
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
        if (cur.getQty().compareTo(atPreview) != 0) {
            setLine(lineRow, State.CONFLICT, null, "Halo quantity is now " + cur.getQty().stripTrailingZeros().toPlainString() + ", not the " + atPreview.stripTrailingZeros().toPlainString()
                    + " seen at preview: edited in Halo, not overwritten");
            return;
        }
        String desc = null;
        if ("metered".equals(l.str("line_kind"))) {
            desc = cur.getItemName() + " " + period.monthLabel() + " (avg GB)";
        }
        String payload = BillingStore.linePayload(ri, haloLine, proposed, descriptionField, desc);
        final RiSnapshot.Line before = cur;
        HaloWriteIntent intent = new HaloWriteIntent(Feature.BILLING, "RI_LINE_QTY", "riline:" + haloLine + ":" + run.str("uuid"), "POST", "RecurringInvoice", payload, new Reconciler() {
            @Override
            public Before before(HaloClient c) {
                if (before.getQty().compareTo(proposed) == 0) {
                    return new Before(Before.Action.NO_CHANGE, "quantity is already " + proposed.stripTrailingZeros().toPlainString(), null);
                }
                return new Before(Before.Action.UPDATE, "would change quantity " + before.getQty().stripTrailingZeros().toPlainString() + " to " + proposed.stripTrailingZeros().toPlainString(), null);
            }

            @Override
            public After after(HaloClient c, JsonNode response) {
                JsonNode n = readInvoice(ri);
                RiSnapshot.Line now = n == null ? null : RiSnapshot.parse(n).line(haloLine);
                if (now == null) {
                    return new After(false, "the line cannot be read back", null);
                }
                return now.getQty().compareTo(proposed) == 0 ? new After(true, "", ri) : new After(false, "read back " + now.getQty().stripTrailingZeros().toPlainString()
                        + ", expected " + proposed.stripTrailingZeros().toPlainString(), null);
            }
        }, "RecurringInvoice", ri).byUser(userId);
        HaloWriteResult r = writer.submit(intent);
        State s = stateOf(r.getState(), mode);
        setLine(lineRow, s, r.getOutboxId() == 0 ? null : r.getOutboxId(), r.getMessage());
        if (s == State.APPLIED) {
            HaloDb.update("UPDATE cloud.halo_billing_line SET last_written_qty = proposed_qty WHERE id = ?", lineRow);
        }
    }

    static State stateOf(OutboxState o, Mode mode) {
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

    static boolean isHaloError(Exception e) {
        return e instanceof HaloApiException;
    }
}
