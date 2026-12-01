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
package org.apache.cloudstack.voice.cdr;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.inject.Inject;

import org.apache.cloudstack.voice.carrier.CarrierCdr;
import org.apache.cloudstack.voice.carrier.CdrRow;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * OTW invoice reconciliation (DESIGN 6.6, D10): a check, not the billing source. The invoice's CDR CSV is matched row by row on
 * {@code (Call ID, Date Time)}. Rows the import missed are inserted like any other row and billed as a true-up: a call whose time lies in a period that
 * already has an applied Halo run stays unbilled until the next open period, so a billed month is never reopened. The invoice total is compared with
 * the CDR rows' prices; a difference raises an alert and never blocks billing.
 */
public class CdrReconciler {
    private static final Logger LOG = LogManager.getLogger(CdrReconciler.class);
    /** Within a dollar, as the design says. */
    static final BigDecimal TOLERANCE = BigDecimal.ONE;
    /** The portal has 44 invoices since 2023; only the cycle that matters for billing is fetched. */
    static final int LOOKBACK_DAYS = 35;
    static final int MAX_PER_RUN = 2;

    @Inject
    private CdrImporter importer;
    @Inject
    private VoiceAlerts alerts;

    /** What one invoice came to. */
    public static final class Outcome {
        public String invoice;
        public int invoiceRows;
        public int present;
        public int inserted;
        public int insertedInClosedPeriods;
        public int extra;
        public BigDecimal invoiceUsage;
        public BigDecimal cdrTotal;
        public String state;
        public final Set<LocalDate> usageDays = new HashSet<>();
    }

    // ---------------------------------------------------------------- schedule (6.6 item 1)

    /** The 28th (carrier date) that opened the current invoice cycle: today's month if the day is 28 or later, else the previous month's. */
    static LocalDate cycleStart(LocalDate today) {
        LocalDate m = today.getDayOfMonth() >= 28 ? today : today.minusMonths(1);
        return m.withDayOfMonth(28);
    }

    /**
     * True when the statement should be read now: hourly (every tick) from the 28th until this cycle's invoice has been seen, otherwise once a day.
     */
    static boolean due(Instant now, Instant lastCheck, boolean seenThisCycle, ZoneId carrierZone) {
        LocalDate today = now.atZone(carrierZone).toLocalDate();
        if (today.getDayOfMonth() >= 28 && !seenThisCycle) {
            return true;
        }
        return lastCheck == null || !lastCheck.plus(Duration.ofHours(24)).isAfter(now);
    }

    /** True when no invoice has appeared {@code alertHours} after 00:00 carrier time on the 28th. */
    static boolean invoiceOverdue(Instant now, boolean seenThisCycle, int alertHours, ZoneId carrierZone) {
        LocalDate today = now.atZone(carrierZone).toLocalDate();
        if (seenThisCycle || today.getDayOfMonth() < 28) {
            return false;
        }
        return now.isAfter(CdrTime.dayStart(today.withDayOfMonth(28), carrierZone).plus(Duration.ofHours(alertHours)));
    }

    /** The totals check (6.6 item 5): the invoice's usage amount and the sum of its CDR prices agree within a dollar. */
    static boolean withinTolerance(BigDecimal invoiceUsage, BigDecimal cdrTotal) {
        return invoiceUsage != null && invoiceUsage.subtract(cdrTotal).abs().compareTo(TOLERANCE) <= 0;
    }

    boolean seenThisCycle(long providerId, Instant now, ZoneId carrierZone) {
        LocalDate start = cycleStart(now.atZone(carrierZone).toLocalDate());
        return VoiceDb.queryOne("SELECT id FROM cloud.voice_cdr_reconcile WHERE provider_id = ? AND invoice_date >= ? LIMIT 1", providerId, java.sql.Date.valueOf(start)) != null;
    }

    // ---------------------------------------------------------------- one run

    /** Checks the statement and reconciles new (and still mismatched) invoices. Returns what was done; {@code null} when nothing was due. */
    public List<Outcome> run(long providerId, CarrierCdr cdr, String lastCheck, ZoneId z, CdrAttributor.Lookups lookups, Instant now, int alertHours) {
        boolean seen = seenThisCycle(providerId, now, z);
        alerts.raiseOnTransition("voice.cdr.invoice." + providerId, invoiceOverdue(now, seen, alertHours, z) ? VoiceAlerts.State.FAULT : VoiceAlerts.State.OK,
                "No new OTW invoice", "OTW has not issued an invoice " + alertHours + " hours after 00:00 on the 28th. Voice billing does not wait for it; reconciliation is only a check.");
        Instant last = lastCheck == null ? null : Instant.parse(lastCheck);
        if (!due(now, last, seen, z)) {
            return null;
        }
        List<Map<String, String>> statement = cdr.statement();
        LocalDate since = CdrConfig.billingStart().atZone(z).toLocalDate().minusDays(LOOKBACK_DAYS);
        List<Outcome> done = new ArrayList<>();
        List<String[]> todo = new ArrayList<>();
        for (Map<String, String> row : statement) {
            if (!"invoice".equalsIgnoreCase(row.get("type")) || row.get("reference") == null || row.get("reference").isEmpty()) {
                continue;
            }
            LocalDate date = parseDate(row.get("date"));
            if (date != null && date.isBefore(since)) {
                continue;
            }
            VoiceDb.Row known = VoiceDb.queryOne("SELECT state FROM cloud.voice_cdr_reconcile WHERE provider_id = ? AND invoice_number = ?", providerId, row.get("reference"));
            if (known != null && !"mismatch".equals(known.str("state"))) {
                continue;
            }
            todo.add(new String[] {row.get("reference"), date == null ? null : date.toString(), row.get("debit")});
        }
        todo.sort((a, b) -> a[0].compareTo(b[0]));
        if (!todo.isEmpty()) {
            BigDecimal recurring = recurringTotal(cdr);
            for (String[] t : todo.subList(0, Math.min(MAX_PER_RUN, todo.size()))) {
                BigDecimal debit = money(t[2]);
                done.add(reconcileInvoice(providerId, cdr, t[0], t[1] == null ? null : LocalDate.parse(t[1]), debit == null ? null : debit.abs().subtract(recurring), z, lookups, now,
                        false));
            }
        }
        return done;
    }

    /**
     * The invoice history older than the reconcile window ({@code cdr_history}, run on request only): every statement invoice dated before the window
     * that has no reconcile row yet is fetched and imported like a reconciliation, oldest first. It is recorded as {@code fetched}, with no usage
     * comparison and no alert: an old debit includes that month's recurring charges, which the portal no longer lists. These calls lie before
     * {@code voice.billing.start}, and every billing selection starts there, so they are history only. A fetched invoice is skipped next time, and
     * the import upserts on {@code (Call ID, Date Time)}, so a run can be repeated or resumed.
     */
    public List<Outcome> importHistory(long providerId, CarrierCdr cdr, ZoneId z, CdrAttributor.Lookups lookups, Instant now) {
        LocalDate since = CdrConfig.billingStart().atZone(z).toLocalDate().minusDays(LOOKBACK_DAYS);
        Set<String> known = new HashSet<>();
        for (VoiceDb.Row r : VoiceDb.query("SELECT invoice_number FROM cloud.voice_cdr_reconcile WHERE provider_id = ?", providerId)) {
            known.add(r.str("invoice_number"));
        }
        List<Outcome> done = new ArrayList<>();
        for (String[] t : historyInvoices(cdr.statement(), since, known)) {
            done.add(reconcileInvoice(providerId, cdr, t[1], LocalDate.parse(t[0]), null, z, lookups, now, true));
        }
        return done;
    }

    /** The statement's invoices dated before {@code since} that are not {@code known}, oldest first, as {@code [date, number]}. */
    static List<String[]> historyInvoices(List<Map<String, String>> statement, LocalDate since, Set<String> known) {
        List<String[]> todo = new ArrayList<>();
        for (Map<String, String> row : statement) {
            LocalDate date = parseDate(row.get("date"));
            String number = row.get("reference");
            if ("invoice".equalsIgnoreCase(row.get("type")) && number != null && !number.isEmpty() && date != null && date.isBefore(since) && !known.contains(number)) {
                todo.add(new String[] {date.toString(), number});
            }
        }
        todo.sort((a, b) -> a[0].equals(b[0]) ? a[1].compareTo(b[1]) : a[0].compareTo(b[0]));
        return todo;
    }

    private static BigDecimal recurringTotal(CarrierCdr cdr) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Map<String, Object> r : cdr.recurring()) {
            BigDecimal v = money(String.valueOf(r.get("value")));
            if (v != null) {
                sum = sum.add(v);
            }
        }
        return sum;
    }

    static BigDecimal money(String s) {
        if (s == null) {
            return null;
        }
        String t = s.replace("$", "").replace(",", "").trim();
        try {
            return t.isEmpty() ? null : new BigDecimal(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate parseDate(String s) {
        try {
            return s == null ? null : LocalDate.parse(s.trim().substring(0, 10));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Reconciles one invoice: fetches its CDR CSV, inserts the rows the import missed, stamps the invoice number on every matched row, counts the rows
     * the invoice lacks, and compares the invoice's usage total with the CDR prices.
     */
    Outcome reconcileInvoice(long providerId, CarrierCdr cdr, String number, LocalDate date, BigDecimal invoiceUsage, ZoneId z, CdrAttributor.Lookups lookups, Instant now,
            boolean history) {
        List<CdrRow> rows = cdr.invoiceCdrs(number);
        for (CdrRow r : rows) {
            r.invoiceNumber = number;
        }
        CdrImporter.Stats st = importer.importRows(providerId, rows, "invoice", z, lookups, now);
        Outcome o = new Outcome();
        o.invoice = number;
        o.invoiceRows = rows.size() - st.invalid;
        o.inserted = st.inserted;
        o.present = o.invoiceRows - st.inserted;
        o.usageDays.addAll(st.usageDays);
        o.insertedInClosedPeriods = inClosedPeriods(st.insertedStarts);
        BigDecimal total = BigDecimal.ZERO;
        Instant min = null;
        Instant max = null;
        for (CdrRow r : rows) {
            CdrImporter.Parsed p = CdrImporter.parse(r, z);
            if (p != null) {
                total = total.add(p.priceInc);
                min = min == null || p.start.isBefore(min) ? p.start : min;
                max = max == null || p.start.isAfter(max) ? p.start : max;
            }
        }
        o.cdrTotal = total;
        o.invoiceUsage = invoiceUsage;
        if (min != null) {
            VoiceDb.Row inWindow = VoiceDb.queryOne("SELECT COUNT(*) AS n FROM cloud.voice_cdr WHERE provider_id = ? AND start_utc >= ? AND start_utc <= ?", providerId, min, max);
            o.extra = (int) Math.max(0, (inWindow == null ? 0 : inWindow.lng("n", 0)) - o.invoiceRows);
        }
        boolean ok = withinTolerance(invoiceUsage, total);
        o.state = history ? "fetched" : ok ? "reconciled" : "mismatch";
        String detail = history ? "history import: CDR prices " + total.setScale(2, java.math.RoundingMode.HALF_UP) + " inc GST; before voice.billing.start, not billed"
                : ok ? null : "invoice usage " + (invoiceUsage == null ? "unknown" : invoiceUsage.setScale(2, java.math.RoundingMode.HALF_UP)) + " against CDR prices "
                + total.setScale(2, java.math.RoundingMode.HALF_UP);
        VoiceDb.update("INSERT INTO cloud.voice_cdr_reconcile (uuid, provider_id, invoice_number, invoice_date, period_from, period_to, invoice_rows, present_rows, inserted_rows, "
                + "inserted_in_closed_periods, extra_rows, invoice_total, cdr_total, state, detail, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE "
                + "invoice_rows = VALUES(invoice_rows), inserted_rows = inserted_rows + VALUES(inserted_rows), present_rows = invoice_rows - inserted_rows, "
                + "inserted_in_closed_periods = inserted_in_closed_periods + VALUES(inserted_in_closed_periods), extra_rows = VALUES(extra_rows), invoice_total = VALUES(invoice_total), "
                + "cdr_total = VALUES(cdr_total), state = IF(state = 'accepted', state, VALUES(state)), detail = VALUES(detail)",
                UUID.randomUUID().toString(), providerId, number, date == null ? null : java.sql.Date.valueOf(date), min, max, o.invoiceRows, o.present, o.inserted,
                o.insertedInClosedPeriods, o.extra, invoiceUsage, total, o.state, detail, now);
        if (!ok && !history) {
            alerts.raise("OTW invoice " + number + " does not reconcile", "Voice: invoice " + number + ": " + detail + ". Billing is not blocked; an admin may accept it with a reason.");
        }
        LOG.info("Voice CDR reconcile {}: {} rows, {} missing (inserted, {} in closed periods), {} extra, {}", number, o.invoiceRows, o.inserted, o.insertedInClosedPeriods, o.extra, o.state);
        return o;
    }

    /** How many of the call times lie in a period window that has an applied Halo run (those go out as a true-up, never into that period). */
    static int countClosed(List<Instant> starts, List<Instant[]> appliedWindows) {
        int n = 0;
        for (Instant s : starts) {
            for (Instant[] w : appliedWindows) {
                if (!s.isBefore(w[0]) && s.isBefore(w[1])) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    private static int inClosedPeriods(List<Instant> starts) {
        if (starts.isEmpty()) {
            return 0;
        }
        List<Instant[]> windows = new ArrayList<>();
        for (VoiceDb.Row r : VoiceDb.query("SELECT DISTINCT period_from, period_to FROM cloud.voice_bill_snapshot WHERE state = 'applied'")) {
            windows.add(new Instant[] {r.instant("period_from"), r.instant("period_to")});
        }
        return countClosed(starts, windows);
    }
}
