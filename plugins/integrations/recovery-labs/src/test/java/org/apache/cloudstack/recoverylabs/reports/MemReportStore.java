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

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** An in-memory {@link ReportStore} that hands out copies, like a database, and refuses a second scheduled key like the unique key does. */
public class MemReportStore implements ReportStore {
    private long seq = 0;
    final Map<Long, ReportRow> rows = new TreeMap<>();

    static ReportRow copy(ReportRow o) {
        if (o == null) {
            return null;
        }
        try {
            ReportRow c = new ReportRow();
            for (Field f : ReportRow.class.getFields()) {
                if (!Modifier.isStatic(f.getModifiers())) {
                    f.set(c, f.get(o));
                }
            }
            return c;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ReportRow noBody(ReportRow r) {
        ReportRow c = copy(r);
        if (c != null) {
            c.body = null;
        }
        return c;
    }

    @Override
    public boolean insert(ReportRow r) {
        if (r.schedKey != null && scheduledExists(r.schedKey)) {
            return false;
        }
        r.id = ++seq;
        rows.put(r.id, copy(r));
        return true;
    }

    @Override
    public ReportRow find(long id) {
        return noBody(rows.get(id));
    }

    @Override
    public ReportRow findByUuid(String uuid) {
        return rows.values().stream().filter(r -> r.uuid.equals(uuid)).map(MemReportStore::noBody).findFirst().orElse(null);
    }

    @Override
    public String body(long id) {
        ReportRow r = rows.get(id);
        return r == null ? null : r.body;
    }

    @Override
    public List<ReportRow> list(Long domainId, String runUuid, String kind, String period, int limit) {
        return rows.values().stream().filter(r -> (domainId == null || r.domainId == domainId) && (runUuid == null || runUuid.equals(r.runUuid))
                && (kind == null || kind.equals(r.kind)) && (period == null || period.equals(r.period)))
                .sorted(Comparator.comparing((ReportRow r) -> r.generated).thenComparingLong(r -> r.id).reversed()).limit(limit).map(MemReportStore::noBody)
                .collect(Collectors.toList());
    }

    @Override
    public boolean scheduledExists(String schedKey) {
        return rows.values().stream().anyMatch(r -> schedKey.equals(r.schedKey));
    }

    @Override
    public boolean failureNoted(long jobId, String dedupe) {
        return rows.values().stream().anyMatch(r -> r.jobId != null && r.jobId == jobId && dedupe.equals(r.haloDedupe) && ReportRow.RUN.equals(r.kind)
                && ("Not verified".equals(r.result) || "Error".equals(r.result))
                && (ReportRow.HALO_SENT.equals(r.haloNoteState) || ReportRow.HALO_DRY_RUN.equals(r.haloNoteState)));
    }

    @Override
    public void saveHalo(ReportRow r) {
        ReportRow s = rows.get(r.id);
        s.haloNoteState = r.haloNoteState;
        s.haloNoteDetail = r.haloNoteDetail;
        s.haloNoteText = r.haloNoteText;
        s.haloDedupe = r.haloDedupe;
        s.haloTicketId = r.haloTicketId;
        s.haloSent = r.haloSent;
    }

    @Override
    public List<ReportRow> older(Instant cutoff, int limit) {
        return rows.values().stream().filter(r -> r.generated.isBefore(cutoff)).sorted(Comparator.comparing((ReportRow r) -> r.generated).thenComparingLong(r -> r.id))
                .limit(limit).map(MemReportStore::noBody).collect(Collectors.toList());
    }

    @Override
    public void delete(long id) {
        rows.remove(id);
    }

    List<ReportRow> all() {
        return new ArrayList<>(rows.values());
    }
}
