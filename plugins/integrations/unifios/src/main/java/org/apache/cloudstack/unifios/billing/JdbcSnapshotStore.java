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
package org.apache.cloudstack.unifios.billing;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import org.apache.cloudstack.unifios.core.Db;
import org.apache.cloudstack.unifios.core.Db.Row;

/** {@link SnapshotStore} over {@code uos_billing_snapshot}. */
public class JdbcSnapshotStore implements SnapshotStore {

    @Override
    public Stored find(String key) {
        Row r = Db.queryOne(BillingSql.SNAP_FIND, key);
        if (r == null) {
            return null;
        }
        Set<Long> ids = new HashSet<>();
        String csv = r.str("domain_ids");
        if (csv != null && !csv.isBlank()) {
            for (String s : csv.split(",")) {
                ids.add(Long.parseLong(s.trim()));
            }
        }
        return new Stored(r.str("snapshot_key"), r.str("period_key"), r.instant("period_from"), r.instant("period_to"), r.str("applied_run_uuid"), r.instant("applied_at"), ids);
    }

    @Override
    public void saveIfAbsent(String key, String periodKey, Instant from, Instant to, String rowsJson) {
        Db.update(BillingSql.SNAP_INSERT, key, periodKey, from, to, rowsJson);
    }

    @Override
    public void markApplied(String key, String runUuid, Set<Long> domainIds) {
        StringBuilder sb = new StringBuilder();
        for (Long d : new TreeSet<>(domainIds)) {
            sb.append(sb.length() == 0 ? "" : ",").append(d);
        }
        Db.update(BillingSql.SNAP_APPLY, runUuid, sb.toString(), key);
    }
}
