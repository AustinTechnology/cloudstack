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
import java.util.Optional;
import java.util.UUID;

import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.spi.HostCoreProvider;
import org.apache.cloudstack.licensing.spi.HostCores;

/**
 * The dated host profiles (DESIGN 4.4) and the {@link HostCoreProvider} the day evaluator asks for every host it meets. An absent profile answers empty
 * (cores unknown: an exception row, never zero). The profiles of a day are read once and cached for 30 seconds; every write drops the cache.
 */
public class HostProfileStore implements HostCoreProvider {
    static final String IN_FORCE = "SELECT id, uuid, host_id, sockets, cores_per_socket, edition, note, valid_from, valid_to FROM cloud.spla_host "
            + "WHERE removed IS NULL AND valid_from <= ? AND (valid_to IS NULL OR valid_to > ?)";
    static final String BY_HOST = "SELECT id, uuid, host_id, sockets, cores_per_socket, edition, note, valid_from, valid_to FROM cloud.spla_host "
            + "WHERE removed IS NULL AND host_id = ? ORDER BY valid_from, id";
    static final String INSERT = "INSERT INTO cloud.spla_host (uuid, host_id, sockets, cores_per_socket, edition, note, valid_from, valid_to, created, created_by) VALUES (?,?,?,?,?,?,?,?,?,?)";
    static final String END = "UPDATE cloud.spla_host SET valid_to = ?, ended_by = ? WHERE id = ?";
    static final String WITHDRAW = "UPDATE cloud.spla_host SET removed = ?, ended_by = ? WHERE id = ?";
    private static final long TTL_MS = 30000L;

    private static final class Cached {
        final LocalDate day;
        final long at;
        final Map<Long, HostProfile> byHost;

        Cached(LocalDate day, long at, Map<Long, HostProfile> byHost) {
            this.day = day;
            this.at = at;
            this.byHost = byHost;
        }
    }

    private volatile Cached cached;

    static HostProfile map(Row r) {
        HostProfile p = new HostProfile();
        p.id = r.lng("id", 0);
        p.uuid = r.str("uuid");
        p.hostId = r.lng("host_id", 0);
        p.sockets = r.integer("sockets", 0);
        p.coresPerSocket = r.integer("cores_per_socket", 0);
        p.edition = r.str("edition");
        p.note = r.str("note");
        p.validFrom = r.date("valid_from");
        p.validTo = r.date("valid_to");
        return p;
    }

    /** The profiles applying on {@code day}, by host id. */
    public Map<Long, HostProfile> inForce(LocalDate day) {
        Cached c = cached;
        long now = System.currentTimeMillis();
        if (c != null && c.day.equals(day) && now - c.at < TTL_MS) {
            return c.byHost;
        }
        Map<Long, HostProfile> m = new HashMap<>();
        for (Row r : LicensingDb.query(IN_FORCE, day, day)) {
            HostProfile p = map(r);
            m.put(p.hostId, p);
        }
        cached = new Cached(day, now, m);
        return m;
    }

    @Override
    public Optional<HostCores> cores(long hostId, LocalDate day) {
        HostProfile p = inForce(day).get(hostId);
        return p == null ? Optional.<HostCores>empty() : Optional.of(new HostCores(p.sockets, p.coresPerSocket, p.edition));
    }

    /** Every live row of a host, oldest first (ended rows included). */
    public List<HostProfile> forHost(long hostId) {
        List<HostProfile> out = new ArrayList<>();
        for (Row r : LicensingDb.query(BY_HOST, hostId)) {
            out.add(map(r));
        }
        return out;
    }

    /** Sets the profile from {@code from}; the row covering that day ends there, and the new row stops where a later row starts. */
    public HostProfile set(long hostId, int sockets, int coresPerSocket, String edition, String note, LocalDate from, Long userId) {
        List<DatedRows.Span> spans = new ArrayList<>();
        for (HostProfile h : forHost(hostId)) {
            spans.add(new DatedRows.Span(h.id, h.validFrom, h.validTo));
        }
        DatedRows.Plan plan = DatedRows.planSet(spans, from, null);
        HostProfile p = new HostProfile();
        p.uuid = UUID.randomUUID().toString();
        p.hostId = hostId;
        p.sockets = sockets;
        p.coresPerSocket = coresPerSocket;
        p.edition = edition;
        p.note = note;
        p.validFrom = from;
        p.validTo = plan.newTo;
        LicensingDb.transaction(c -> {
            for (Map.Entry<Long, LocalDate> e : plan.endAt.entrySet()) {
                LicensingDb.update(c, END, e.getValue(), userId, e.getKey());
            }
            for (Long id : plan.withdraw) {
                LicensingDb.update(c, WITHDRAW, Instant.now(), userId, id);
            }
            p.id = LicensingDb.insert(c, INSERT, p.uuid, hostId, sockets, coresPerSocket, edition, note, from, plan.newTo, Instant.now(), userId);
            return null;
        });
        cached = null;
        return p;
    }
}
