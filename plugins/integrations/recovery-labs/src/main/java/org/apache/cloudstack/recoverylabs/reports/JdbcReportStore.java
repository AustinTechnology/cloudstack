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
package org.apache.cloudstack.recoverylabs.reports;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.recoverylabs.core.RlDb;
import org.apache.cloudstack.recoverylabs.core.RlDb.Row;

/** {@link ReportStore} over plain JDBC (the pattern of core's JdbcRlStore). Every statement is a {@code Q_*} constant so tools/sql_audit_report.py can EXPLAIN it. */
public class JdbcReportStore implements ReportStore {
    static final String COLS = "id, uuid, kind, domain_id, halo_client_id, job_id, run_id, run_uuid, period, name, trigger_kind, result, summary, object_key, evidence_id, "
            + "store_detail, sha256, size, sched_key, generated, created_by, halo_note_state, halo_note_detail, halo_note_text, halo_dedupe, halo_ticket_id, halo_sent";

    static final String Q_INSERT = "INSERT INTO cloud.rl_report (uuid, kind, domain_id, halo_client_id, job_id, run_id, run_uuid, period, name, trigger_kind, result, summary, "
            + "object_key, evidence_id, store_detail, sha256, size, body, sched_key, generated, created_by, halo_note_state, halo_note_detail, halo_note_text, halo_dedupe, "
            + "halo_ticket_id, halo_sent) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
    static final String Q_BY_ID = "SELECT " + COLS + " FROM cloud.rl_report WHERE id = ?";
    static final String Q_BY_UUID = "SELECT " + COLS + " FROM cloud.rl_report WHERE uuid = ?";
    static final String Q_BODY = "SELECT body FROM cloud.rl_report WHERE id = ?";
    static final String Q_LIST = "SELECT " + COLS + " FROM cloud.rl_report WHERE (? IS NULL OR domain_id = ?) AND (? IS NULL OR run_uuid = ?) AND (? IS NULL OR kind = ?) "
            + "AND (? IS NULL OR period = ?) ORDER BY generated DESC, id DESC LIMIT ?";
    static final String Q_SCHEDULED = "SELECT COUNT(*) AS n FROM cloud.rl_report WHERE sched_key = ?";
    static final String Q_FAILURE_NOTED = "SELECT COUNT(*) AS n FROM cloud.rl_report WHERE job_id = ? AND halo_dedupe = ? AND kind = 'run' "
            + "AND result IN ('Not verified', 'Error') AND halo_note_state IN ('sent', 'dry_run')";
    static final String Q_SAVE_HALO = "UPDATE cloud.rl_report SET halo_note_state = ?, halo_note_detail = ?, halo_note_text = ?, halo_dedupe = ?, halo_ticket_id = ?, "
            + "halo_sent = ? WHERE id = ?";
    static final String Q_OLDER = "SELECT " + COLS + " FROM cloud.rl_report WHERE generated < ? ORDER BY generated, id LIMIT ?";
    static final String Q_DELETE = "DELETE FROM cloud.rl_report WHERE id = ?";

    private static ReportRow row(Row r) {
        ReportRow x = new ReportRow();
        x.id = r.lng("id", 0);
        x.uuid = r.str("uuid");
        x.kind = r.str("kind");
        x.domainId = r.lng("domain_id", 0);
        x.haloClientId = r.lng("halo_client_id");
        x.jobId = r.lng("job_id");
        x.runId = r.lng("run_id");
        x.runUuid = r.str("run_uuid");
        x.period = r.str("period");
        x.name = r.str("name");
        x.triggerKind = r.str("trigger_kind");
        x.result = r.str("result");
        x.summary = r.str("summary");
        x.objectKey = r.str("object_key");
        x.evidenceId = r.str("evidence_id");
        x.storeDetail = r.str("store_detail");
        x.sha256 = r.str("sha256");
        x.size = r.lng("size", 0);
        x.schedKey = r.str("sched_key");
        x.generated = r.instant("generated");
        x.createdBy = r.lng("created_by");
        x.haloNoteState = r.str("halo_note_state");
        x.haloNoteDetail = r.str("halo_note_detail");
        x.haloNoteText = r.str("halo_note_text");
        x.haloDedupe = r.str("halo_dedupe");
        x.haloTicketId = r.lng("halo_ticket_id");
        x.haloSent = r.instant("halo_sent");
        return x;
    }

    @Override
    public boolean insert(ReportRow r) {
        if (r.schedKey != null && scheduledExists(r.schedKey)) {
            return false;
        }
        try {
            r.id = RlDb.insert(Q_INSERT, r.uuid, r.kind, r.domainId, r.haloClientId, r.jobId, r.runId, r.runUuid, r.period, r.name, r.triggerKind, r.result, r.summary,
                    r.objectKey, r.evidenceId, r.storeDetail, r.sha256, r.size, r.body, r.schedKey, r.generated, r.createdBy, r.haloNoteState, r.haloNoteDetail,
                    r.haloNoteText, r.haloDedupe, r.haloTicketId, r.haloSent);
            return true;
        } catch (RuntimeException e) {
            // another management server took the same scheduled month between the check and the insert: the unique key refused it
            if (r.schedKey != null && String.valueOf(e.getMessage()).toLowerCase().contains("duplicate")) {
                return false;
            }
            throw e;
        }
    }

    @Override
    public ReportRow find(long id) {
        Row r = RlDb.queryOne(Q_BY_ID, id);
        return r == null ? null : row(r);
    }

    @Override
    public ReportRow findByUuid(String uuid) {
        Row r = RlDb.queryOne(Q_BY_UUID, uuid);
        return r == null ? null : row(r);
    }

    @Override
    public String body(long id) {
        Row r = RlDb.queryOne(Q_BODY, id);
        return r == null ? null : r.str("body");
    }

    @Override
    public List<ReportRow> list(Long domainId, String runUuid, String kind, String period, int limit) {
        List<ReportRow> out = new ArrayList<>();
        for (Row r : RlDb.query(Q_LIST, domainId, domainId, runUuid, runUuid, kind, kind, period, period, limit)) {
            out.add(row(r));
        }
        return out;
    }

    @Override
    public boolean scheduledExists(String schedKey) {
        Row r = RlDb.queryOne(Q_SCHEDULED, schedKey);
        return r != null && r.lng("n", 0) > 0;
    }

    @Override
    public boolean failureNoted(long jobId, String dedupe) {
        Row r = RlDb.queryOne(Q_FAILURE_NOTED, jobId, dedupe);
        return r != null && r.lng("n", 0) > 0;
    }

    @Override
    public void saveHalo(ReportRow r) {
        RlDb.update(Q_SAVE_HALO, r.haloNoteState, r.haloNoteDetail, r.haloNoteText, r.haloDedupe, r.haloTicketId, r.haloSent, r.id);
    }

    @Override
    public List<ReportRow> older(Instant cutoff, int limit) {
        List<ReportRow> out = new ArrayList<>();
        for (Row r : RlDb.query(Q_OLDER, cutoff, limit)) {
            out.add(row(r));
        }
        return out;
    }

    @Override
    public void delete(long id) {
        RlDb.update(Q_DELETE, id);
    }
}
