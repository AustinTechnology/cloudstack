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
package org.apache.cloudstack.licensing.report;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.report.ReportBuilder.Adjustment;
import org.apache.cloudstack.licensing.report.ReportBuilder.Exemption;
import org.apache.cloudstack.licensing.report.ReportBuilder.Line;
import org.apache.commons.lang3.StringUtils;

/** The report lane's SQL. Every statement is a constant here so tools/report_db_check.sh audits the shipped text against the real table structures. */
public class ReportStore {
    static final String SELECT_BY_UUID = "SELECT id, uuid, period_key, period_from, period_to, state, generated, generated_by, finalised, finalised_by, catalogue_versions_json, exceptions_json, export_sha256 FROM cloud.spla_report WHERE uuid = ?";
    static final String SELECT_BY_PERIOD = "SELECT id, uuid, period_key, period_from, period_to, state, generated, generated_by, finalised, finalised_by, catalogue_versions_json, exceptions_json, export_sha256 FROM cloud.spla_report WHERE period_key = ?";
    static final String SELECT_ALL = "SELECT id, uuid, period_key, period_from, period_to, state, generated, generated_by, finalised, finalised_by, catalogue_versions_json, exceptions_json, export_sha256 FROM cloud.spla_report ORDER BY period_from DESC LIMIT 200";
    static final String SELECT_UUID = "SELECT uuid FROM cloud.spla_report WHERE id = ?";
    static final String SELECT_ZIP = "SELECT export_zip FROM cloud.spla_report WHERE id = ?";
    static final String LOCK_BY_PERIOD = "SELECT id, state FROM cloud.spla_report WHERE period_key = ? FOR UPDATE";
    static final String INSERT_REPORT = "INSERT INTO cloud.spla_report (uuid, period_key, period_from, period_to, generated, generated_by, catalogue_versions_json, exceptions_json) "
            + "VALUES (?,?,?,?,?,?,?,?)";
    static final String UPDATE_DRAFT = "UPDATE cloud.spla_report SET generated = ?, generated_by = ?, catalogue_versions_json = ?, exceptions_json = ? WHERE id = ? AND state = 'draft'";
    static final String DELETE_LINES = "DELETE FROM cloud.spla_report_line WHERE report_id = ?";
    static final String INSERT_LINE = "INSERT INTO cloud.spla_report_line (report_id, section, product_key, product_version, product_name, part_number, unit, halo_client_id, client_name, "
            + "domain_ids, quantity, vm_count, basis_note, adjusts_period, detail) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
    static final String SELECT_LINES = "SELECT section, product_key, product_version, product_name, part_number, unit, halo_client_id, client_name, domain_ids, quantity, vm_count, basis_note, "
            + "adjusts_period, detail FROM cloud.spla_report_line WHERE report_id = ? ORDER BY id";
    static final String COUNT_LINES = "SELECT report_id, COUNT(*) AS n FROM cloud.spla_report_line GROUP BY report_id";
    static final String FINALISE = "UPDATE cloud.spla_report SET state = 'final', finalised = ?, finalised_by = ?, export_sha256 = ?, export_zip = ? WHERE id = ? AND state = 'draft'";
    static final String INSERT_ADJUSTMENT = "INSERT INTO cloud.spla_report_adjustment (uuid, period_key, adjusts_period, product_key, domain_id, quantity, reason, created, created_by) "
            + "VALUES (?,?,?,?,?,?,?,?,?)";
    static final String SELECT_ADJUSTMENTS = "SELECT product_key, domain_id, quantity, adjusts_period, reason FROM cloud.spla_report_adjustment WHERE period_key = ? ORDER BY id";
    static final String ADJUSTMENT_STATS = "SELECT period_key, COUNT(*) AS n, MAX(created) AS latest FROM cloud.spla_report_adjustment GROUP BY period_key";
    static final String SELECT_EXEMPTIONS = "SELECT product_key, scope, vm_id, domain_id, report, bill, reason, agreement_ref, sa_end_date, note, valid_from, valid_to FROM cloud.spla_assignment "
            + "WHERE removed IS NULL AND reason <> 'declared' AND valid_from < ? AND (valid_to IS NULL OR valid_to > ?) ORDER BY product_key, id";
    static final String SELECT_DAYS = "SELECT day, closed, gap_filled, evaluated FROM cloud.spla_day WHERE day >= ? AND day < ? ORDER BY day";
    static final String SELECT_DATA_MONTHS = "SELECT DISTINCT DATE_FORMAT(day, '%Y-%m') AS ym FROM cloud.spla_day WHERE closed = 1 ORDER BY ym";
    static final String SELECT_FINAL = "SELECT period_key, catalogue_versions_json FROM cloud.spla_report WHERE state = 'final'";

    /** A report row without its export bytes. */
    public static final class ReportRow {
        public long id;
        public String uuid;
        public String periodKey;
        public LocalDate from;
        public LocalDate to;
        public String state;
        public Instant generated;
        public Long generatedBy;
        public Instant finalised;
        public Long finalisedBy;
        public String versionsJson;
        public String exceptionsJson;
        public String exportSha256;

        public boolean isFinal() {
            return "final".equals(state);
        }
    }

    /** What an exemption row says; the subject names are filled by the manager. */
    public static final class ExemptionRow {
        public Exemption exemption = new Exemption();
        public Long vmId;
        public Long domainId;
    }

    public static final class DayRow {
        public LocalDate day;
        public boolean closed;
        public boolean gapFilled;
        public Instant evaluated;
    }

    public static final class AdjustmentStat {
        public int count;
        public Instant latest;
    }

    private static ReportRow map(Row r) {
        ReportRow o = new ReportRow();
        o.id = r.lng("id", 0);
        o.uuid = r.str("uuid");
        o.periodKey = r.str("period_key");
        o.from = r.date("period_from");
        o.to = r.date("period_to");
        o.state = r.str("state");
        o.generated = r.instant("generated");
        o.generatedBy = r.lng("generated_by");
        o.finalised = r.instant("finalised");
        o.finalisedBy = r.lng("finalised_by");
        o.versionsJson = r.str("catalogue_versions_json");
        o.exceptionsJson = r.str("exceptions_json");
        o.exportSha256 = r.str("export_sha256");
        return o;
    }

    public ReportRow byUuid(String uuid) {
        Row r = LicensingDb.queryOne(SELECT_BY_UUID, uuid);
        return r == null ? null : map(r);
    }

    public ReportRow byPeriod(String periodKey) {
        Row r = LicensingDb.queryOne(SELECT_BY_PERIOD, periodKey);
        return r == null ? null : map(r);
    }

    public List<ReportRow> all() {
        List<ReportRow> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_ALL)) {
            out.add(map(r));
        }
        return out;
    }

    public byte[] zip(long id) {
        Row r = LicensingDb.queryOne(SELECT_ZIP, id);
        return r == null ? null : (byte[]) r.get("export_zip");
    }

    public Map<Long, Integer> lineCounts() {
        Map<Long, Integer> m = new HashMap<>();
        for (Row r : LicensingDb.query(COUNT_LINES)) {
            m.put(r.lng("report_id", 0), r.integer("n", 0));
        }
        return m;
    }

    public Map<String, AdjustmentStat> adjustmentStats() {
        Map<String, AdjustmentStat> m = new HashMap<>();
        for (Row r : LicensingDb.query(ADJUSTMENT_STATS)) {
            AdjustmentStat s = new AdjustmentStat();
            s.count = r.integer("n", 0);
            s.latest = r.instant("latest");
            m.put(r.str("period_key"), s);
        }
        return m;
    }

    /**
     * Creates the draft of a period or rebuilds the existing draft, with its lines, in one transaction. The row is locked first, so a finalise that
     * got there before is seen and the rebuild refuses: a final report is never written again.
     */
    public String saveDraft(String periodKey, LocalDate from, LocalDate to, Instant now, Long userId, String versionsJson, String exceptionsJson, List<Line> lines) {
        return LicensingDb.transaction(c -> {
            List<Row> existing = LicensingDb.query(c, LOCK_BY_PERIOD, periodKey);
            long id;
            String uuid;
            if (existing.isEmpty()) {
                uuid = UUID.randomUUID().toString();
                id = LicensingDb.insert(c, INSERT_REPORT, uuid, periodKey, from, to, now, userId, versionsJson, exceptionsJson);
            } else {
                id = existing.get(0).lng("id", 0);
                if (!"draft".equals(existing.get(0).str("state"))) {
                    throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "The report of " + periodKey + " is final and is never rebuilt. Record a correction in a later period instead.");
                }
                LicensingDb.update(c, UPDATE_DRAFT, now, userId, versionsJson, exceptionsJson, id);
                LicensingDb.update(c, DELETE_LINES, id);
                uuid = LicensingDb.query(c, SELECT_UUID, id).get(0).str("uuid");
            }
            for (Line l : lines) {
                LicensingDb.insert(c, INSERT_LINE, id, l.section, l.productKey, l.productVersion, StringUtils.abbreviate(l.productName, 128), StringUtils.abbreviate(l.partNumber, 64),
                        StringUtils.abbreviate(l.unit, 16), l.haloClientId, StringUtils.abbreviate(l.clientName, 255), StringUtils.abbreviate(l.domainIds, 255), l.quantity, l.vmCount,
                        StringUtils.abbreviate(l.basisNote, 512), l.adjustsPeriod, StringUtils.abbreviate(l.detail, 1024));
            }
            return uuid;
        });
    }

    public List<Line> lines(long reportId) {
        List<Line> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_LINES, reportId)) {
            Line l = new Line();
            l.section = r.str("section");
            l.productKey = r.str("product_key");
            l.productVersion = r.integer("product_version", 0);
            l.productName = r.str("product_name");
            l.partNumber = r.str("part_number");
            l.unit = r.str("unit");
            l.haloClientId = r.lng("halo_client_id");
            l.clientName = r.str("client_name");
            l.domainIds = r.str("domain_ids");
            l.quantity = r.dec("quantity");
            l.vmCount = r.integer("vm_count", 0);
            l.basisNote = r.str("basis_note");
            l.adjustsPeriod = r.str("adjusts_period");
            l.detail = r.str("detail");
            out.add(l);
        }
        return out;
    }

    /** Freezes a draft. Returns false when it was no longer a draft (finalised by someone else first). */
    public boolean finalise(long id, Instant now, Long userId, String sha256, byte[] zip) {
        return LicensingDb.update(FINALISE, now, userId, sha256, zip, id) == 1;
    }

    public String insertAdjustment(String periodKey, String adjustsPeriod, String productKey, Long domainId, BigDecimal quantity, String reason, Instant now, Long userId) {
        String uuid = UUID.randomUUID().toString();
        LicensingDb.insert(INSERT_ADJUSTMENT, uuid, periodKey, adjustsPeriod, productKey, domainId, quantity, StringUtils.abbreviate(reason, 512), now, userId);
        return uuid;
    }

    public List<Adjustment> adjustments(String periodKey) {
        List<Adjustment> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_ADJUSTMENTS, periodKey)) {
            Adjustment a = new Adjustment();
            a.productKey = r.str("product_key");
            a.domainId = r.lng("domain_id");
            a.quantity = r.dec("quantity");
            a.adjustsPeriod = r.str("adjusts_period");
            a.reason = r.str("reason");
            out.add(a);
        }
        return out;
    }

    /** Exemption rows (every assignment whose reason is not {@code declared}) that overlap the period {@code [from, to)} and had not ended by SA before it. */
    public List<ExemptionRow> exemptions(LocalDate from, LocalDate to) {
        List<ExemptionRow> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_EXEMPTIONS, to, from)) {
            LocalDate saEnd = r.date("sa_end_date");
            if (saEnd != null && saEnd.isBefore(from)) {
                continue;
            }
            ExemptionRow e = new ExemptionRow();
            e.vmId = r.lng("vm_id");
            e.domainId = r.lng("domain_id");
            Exemption x = e.exemption;
            x.productKey = r.str("product_key");
            x.scope = r.str("scope");
            x.report = r.bool("report");
            x.bill = r.bool("bill");
            x.reason = r.str("reason");
            x.agreementRef = r.str("agreement_ref");
            x.saEndDate = saEnd;
            x.note = r.str("note");
            x.validFrom = r.date("valid_from");
            x.validTo = r.date("valid_to");
            out.add(e);
        }
        return out;
    }

    public List<DayRow> days(LocalDate from, LocalDate toExclusive) {
        List<DayRow> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_DAYS, from, toExclusive)) {
            DayRow d = new DayRow();
            d.day = r.date("day");
            d.closed = r.bool("closed");
            d.gapFilled = r.bool("gap_filled");
            d.evaluated = r.instant("evaluated");
            out.add(d);
        }
        return out;
    }

    /** Months (yyyy-MM) that have at least one closed day. */
    public List<String> monthsWithData() {
        List<String> out = new ArrayList<>();
        for (Row r : LicensingDb.query(SELECT_DATA_MONTHS)) {
            out.add(r.str("ym"));
        }
        return out;
    }
}
