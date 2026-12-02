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
package org.apache.cloudstack.licensing.windows;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;

/**
 * The per-VM class overrides (DESIGN 4.2 step 1). The sampler asks for the overrides in force on a day once per VM, so the map of a day is cached for
 * 30 seconds; every write drops the cache.
 */
public class VmClassStore {
    static final String IN_FORCE = "SELECT id, uuid, vm_id, os_class, reason, valid_from, valid_to FROM cloud.spla_vm_class "
            + "WHERE removed IS NULL AND valid_from <= ? AND (valid_to IS NULL OR valid_to > ?)";
    static final String BY_VM = "SELECT id, uuid, vm_id, os_class, reason, valid_from, valid_to FROM cloud.spla_vm_class WHERE removed IS NULL AND vm_id = ? ORDER BY valid_from, id";
    static final String INSERT = "INSERT INTO cloud.spla_vm_class (uuid, vm_id, os_class, reason, valid_from, valid_to, created, created_by) VALUES (?,?,?,?,?,?,?,?)";
    static final String END = "UPDATE cloud.spla_vm_class SET valid_to = ?, ended_by = ? WHERE id = ?";
    static final String WITHDRAW = "UPDATE cloud.spla_vm_class SET removed = ?, ended_by = ? WHERE id = ?";
    private static final long TTL_MS = 30000L;

    private static final class Cached {
        final LocalDate day;
        final long at;
        final Map<Long, OsOverride> byVm;

        Cached(LocalDate day, long at, Map<Long, OsOverride> byVm) {
            this.day = day;
            this.at = at;
            this.byVm = byVm;
        }
    }

    private volatile Cached cached;

    static OsOverride map(Row r) {
        OsOverride o = new OsOverride();
        o.id = r.lng("id", 0);
        o.uuid = r.str("uuid");
        o.vmId = r.lng("vm_id", 0);
        o.osClass = r.str("os_class");
        o.reason = r.str("reason");
        o.validFrom = r.date("valid_from");
        o.validTo = r.date("valid_to");
        return o;
    }

    /** The overrides applying on {@code day}, by VM id. */
    public Map<Long, OsOverride> inForce(LocalDate day) {
        Cached c = cached;
        long now = System.currentTimeMillis();
        if (c != null && c.day.equals(day) && now - c.at < TTL_MS) {
            return c.byVm;
        }
        Map<Long, OsOverride> m = new HashMap<>();
        for (Row r : LicensingDb.query(IN_FORCE, day, day)) {
            OsOverride o = map(r);
            m.put(o.vmId, o);
        }
        cached = new Cached(day, now, m);
        return m;
    }

    /** Every live row of a VM, oldest first (ended rows included). */
    public List<OsOverride> forVm(long vmId) {
        List<OsOverride> out = new ArrayList<>();
        for (Row r : LicensingDb.query(BY_VM, vmId)) {
            out.add(map(r));
        }
        return out;
    }

    private static List<DatedRows.Span> spans(List<OsOverride> rows) {
        List<DatedRows.Span> s = new ArrayList<>();
        for (OsOverride o : rows) {
            s.add(new DatedRows.Span(o.id, o.validFrom, o.validTo));
        }
        return s;
    }

    private void apply(java.sql.Connection c, DatedRows.Plan plan, Long userId) throws java.sql.SQLException {
        for (Map.Entry<Long, LocalDate> e : plan.endAt.entrySet()) {
            LicensingDb.update(c, END, e.getValue(), userId, e.getKey());
        }
        for (Long id : plan.withdraw) {
            LicensingDb.update(c, WITHDRAW, Instant.now(), userId, id);
        }
    }

    /** Sets the override from {@code from}; the previous row ends there. Returns the new row. */
    public OsOverride set(long vmId, String osClass, String reason, LocalDate from, LocalDate to, Long userId) {
        DatedRows.Plan plan = DatedRows.planSet(spans(forVm(vmId)), from, to);
        OsOverride o = new OsOverride();
        o.uuid = UUID.randomUUID().toString();
        o.vmId = vmId;
        o.osClass = osClass;
        o.reason = reason;
        o.validFrom = from;
        o.validTo = plan.newTo;
        LicensingDb.transaction(c -> {
            apply(c, plan, userId);
            o.id = LicensingDb.insert(c, INSERT, o.uuid, vmId, osClass, reason, from, plan.newTo, Instant.now(), userId);
            return null;
        });
        cached = null;
        return o;
    }

    /** Clears the override from {@code from}. Returns how many rows were ended or withdrawn (0: nothing to clear). */
    public int clear(long vmId, LocalDate from, Long userId) {
        DatedRows.Plan plan = DatedRows.planClear(spans(forVm(vmId)), from);
        if (plan.touched() == 0) {
            return 0;
        }
        LicensingDb.transaction(c -> {
            apply(c, plan, userId);
            return null;
        });
        cached = null;
        return plan.touched();
    }
}
