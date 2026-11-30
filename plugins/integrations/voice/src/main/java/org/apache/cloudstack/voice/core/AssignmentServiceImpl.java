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
package org.apache.cloudstack.voice.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.cloudstack.voice.spi.AssignmentRow;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.SubjectType;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Dated subject to domain mapping (DESIGN 4). Times are UTC and windows are {@code [valid_from, valid_to)}. Rows are never edited, only ended or
 * voided. The most specific row wins: an exact number beats a range pattern ({@code 6186170507#}) matched by prefix, longest prefix first.
 */
public class AssignmentServiceImpl implements AssignmentService {
    private static final String OPEN_AT = "voided IS NULL AND valid_from <= ? AND (valid_to IS NULL OR valid_to > ?)";

    @Override
    public Long resolve(SubjectType type, String subjectKey, Instant instant) {
        OwnerRef o = owner(type, null, subjectKey, instant);
        return o == null ? null : o.domainId;
    }

    @Override
    public OwnerRef owner(SubjectType type, Long providerId, String subjectKey, Instant instant) {
        Row exact = VoiceDb.queryOne("SELECT domain_id, shared, subject_key FROM cloud.voice_assignment WHERE subject_type = ? AND subject_key = ? "
                + "AND (? IS NULL OR provider_id IS NULL OR provider_id = ?) AND " + OPEN_AT + " ORDER BY valid_from DESC LIMIT 1",
                type.db(), subjectKey, providerId, providerId, instant, instant);
        if (exact != null) {
            return new OwnerRef(exact.lng("domain_id", 0), exact.bool("shared"), exact.str("subject_key"));
        }
        if (type != SubjectType.DID) {
            return null;
        }
        Row range = VoiceDb.queryOne("SELECT domain_id, shared, subject_key FROM cloud.voice_assignment WHERE subject_type = 'did' AND subject_key LIKE '%#' "
                + "AND ? LIKE CONCAT(TRIM(TRAILING '#' FROM subject_key), '%') AND (? IS NULL OR provider_id IS NULL OR provider_id = ?) AND " + OPEN_AT
                + " ORDER BY LENGTH(subject_key) DESC, valid_from DESC LIMIT 1", subjectKey, providerId, providerId, instant, instant);
        return range == null ? null : new OwnerRef(range.lng("domain_id", 0), range.bool("shared"), range.str("subject_key"));
    }

    @Override
    public AssignmentRow assign(SubjectType type, Long providerId, String subjectKey, long domainId, boolean shared, Instant from, Long actorUserId) {
        String uuid = UUID.randomUUID().toString();
        // one atomic statement: no overlapping window per (type, key) across providers (same rule as owner(): NULL matches any), so two writers cannot both pass
        int n = VoiceDb.update("INSERT INTO cloud.voice_assignment (uuid, subject_type, provider_id, subject_key, shared, domain_id, valid_from, created_by, created) "
                + "SELECT ?, ?, ?, ?, ?, ?, ?, ?, ? FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM cloud.voice_assignment WHERE subject_type = ? AND (? IS NULL OR provider_id IS NULL OR provider_id = ?) "
                + "AND subject_key = ? AND voided IS NULL AND (valid_to IS NULL OR valid_to > ?))",
                uuid, type.db(), providerId, subjectKey, shared, domainId, from, actorUserId, Instant.now(),
                type.db(), providerId, providerId, subjectKey, from);
        if (n == 0) {
            throw new CloudRuntimeException(type.db() + " " + subjectKey + " is already assigned from or after " + from + "; end the current assignment first");
        }
        return toRow(VoiceDb.queryOne("SELECT * FROM cloud.voice_assignment WHERE uuid = ?", uuid));
    }

    @Override
    public boolean end(SubjectType type, Long providerId, String subjectKey, Instant at, Long actorUserId) {
        return VoiceDb.update("UPDATE cloud.voice_assignment SET valid_to = ? WHERE subject_type = ? AND provider_id <=> ? AND subject_key = ? "
                + "AND voided IS NULL AND valid_to IS NULL AND valid_from <= ?", at, type.db(), providerId, subjectKey, at) > 0;
    }

    /** Voids a row. Refused once an applied billing snapshot of the domain overlaps its window (when the CDR lane's table exists). */
    public void voidRow(String uuid, String reason, Long actorUserId) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_assignment WHERE uuid = ? AND voided IS NULL", uuid);
        if (r == null) {
            throw new CloudRuntimeException("Assignment not found or already voided");
        }
        if (VoiceDb.tableExists("voice_bill_snapshot")) {
            Row used = VoiceDb.queryOne("SELECT id FROM cloud.voice_bill_snapshot WHERE domain_id = ? AND state = 'applied' AND period_to > ? AND period_from < COALESCE(?, '9999-12-31') LIMIT 1",
                    r.lng("domain_id", 0), r.instant("valid_from"), r.instant("valid_to"));
            if (used != null) {
                throw new CloudRuntimeException("This assignment cannot be voided: an applied Halo billing run already used it. End it instead.");
            }
        }
        VoiceDb.update("UPDATE cloud.voice_assignment SET voided = ?, voided_by = ?, void_reason = ? WHERE uuid = ? AND voided IS NULL", Instant.now(), actorUserId, reason, uuid);
    }

    @Override
    public List<AssignmentRow> list(SubjectType type, Long domainId) {
        StringBuilder sql = new StringBuilder("SELECT * FROM cloud.voice_assignment WHERE 1 = 1");
        List<Object> p = new ArrayList<>();
        if (type != null) {
            sql.append(" AND subject_type = ?");
            p.add(type.db());
        }
        if (domainId != null) {
            sql.append(" AND domain_id = ?");
            p.add(domainId);
        }
        sql.append(" ORDER BY subject_type, subject_key, valid_from");
        List<AssignmentRow> out = new ArrayList<>();
        for (Row r : VoiceDb.query(sql.toString(), p.toArray())) {
            out.add(toRow(r));
        }
        return out;
    }

    public AssignmentRow findByUuid(String uuid) {
        Row r = VoiceDb.queryOne("SELECT * FROM cloud.voice_assignment WHERE uuid = ?", uuid);
        return r == null ? null : toRow(r);
    }

    static AssignmentRow toRow(Row r) {
        AssignmentRow a = new AssignmentRow();
        a.id = r.lng("id", 0);
        a.uuid = r.str("uuid");
        a.subjectType = SubjectType.fromDb(r.str("subject_type"));
        a.providerId = r.lng("provider_id");
        a.subjectKey = r.str("subject_key");
        a.shared = r.bool("shared");
        a.domainId = r.lng("domain_id", 0);
        a.validFrom = r.instant("valid_from");
        a.validTo = r.instant("valid_to");
        a.voided = r.instant("voided");
        a.voidReason = r.str("void_reason");
        return a;
    }
}
