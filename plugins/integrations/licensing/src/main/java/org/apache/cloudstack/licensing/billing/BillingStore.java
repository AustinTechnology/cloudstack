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
package org.apache.cloudstack.licensing.billing;

import java.time.Instant;
import java.util.List;

import org.apache.cloudstack.licensing.billing.MeterQuantities.Qty;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;

/** {@code cloud.spla_bill_snapshot} (DESIGN 9.2). Every statement is a constant, so tools/sql_audit.py audits the text that ships. */
public class BillingStore {
    static final String SUPERSEDE = "UPDATE cloud.spla_bill_snapshot SET state = 'superseded' WHERE period_key = ? AND state = 'previewed' AND snapshot_key <> ?";
    static final String REVIVE = "UPDATE cloud.spla_bill_snapshot SET state = 'previewed' WHERE snapshot_key = ? AND state = 'superseded'";
    static final String KEY_ROWS = "SELECT COUNT(*) AS n FROM cloud.spla_bill_snapshot WHERE snapshot_key = ?";
    static final String INSERT = "INSERT INTO cloud.spla_bill_snapshot (snapshot_key, period_key, domain_id, meter_key, quantity, raw_quantity, state, created) VALUES (?,?,?,?,?,?,'previewed',?)";
    static final String DOMAIN_ROWS = "SELECT id, period_key, meter_key, quantity, state FROM cloud.spla_bill_snapshot WHERE snapshot_key = ? AND domain_id = ?";
    static final String APPLIED_ELSEWHERE = "SELECT snapshot_key, quantity FROM cloud.spla_bill_snapshot WHERE period_key = ? AND domain_id = ? AND meter_key = ? AND state = 'applied' AND snapshot_key <> ?";
    static final String MARK_APPLIED = "UPDATE cloud.spla_bill_snapshot SET state = 'applied', applied = ?, run_uuid = ? WHERE id = ? AND state = 'previewed'";
    static final String LIST = "SELECT snapshot_key, period_key, domain_id, meter_key, quantity, raw_quantity, state, created, applied, run_uuid FROM cloud.spla_bill_snapshot "
            + "WHERE (? IS NULL OR period_key = ?) AND (? IS NULL OR domain_id = ?) AND (? IS NULL OR state = ?) ORDER BY id DESC LIMIT 2000";

    /**
     * Stores a read. Other previewed snapshots of the period become superseded (an applied one never changes); the same key again is the same snapshot, so a
     * superseded copy of it is revived rather than duplicated.
     */
    public void save(String periodKey, String snapshotKey, List<Qty> rows) {
        Instant now = Instant.now();
        LicensingDb.transaction(c -> {
            LicensingDb.update(c, SUPERSEDE, periodKey, snapshotKey);
            long have = LicensingDb.query(c, KEY_ROWS, snapshotKey).get(0).lng("n", 0);
            if (have > 0) {
                LicensingDb.update(c, REVIVE, snapshotKey);
            } else {
                for (Qty q : rows) {
                    LicensingDb.insert(c, INSERT, snapshotKey, periodKey, q.domainId, q.meterKey, q.quantity, q.raw, now);
                }
            }
            return null;
        });
    }

    public long rowsOfKey(String snapshotKey) {
        return LicensingDb.queryOne(KEY_ROWS, snapshotKey).lng("n", 0);
    }

    /**
     * Marks the domains' rows of the snapshot applied, in one transaction. Throws {@link IllegalStateException} when a row was superseded or an applied row
     * of the same period, domain and meter carries a different quantity (the days are frozen, so this means the read changed after HaloPSA previewed).
     * Idempotent: an applied row stays applied. Returns the number of rows newly applied.
     */
    public int apply(String periodKey, String snapshotKey, String runUuid, Iterable<Long> domainIds) {
        Instant now = Instant.now();
        return LicensingDb.transaction(c -> {
            int newly = 0;
            for (Long domain : domainIds) {
                for (Row r : LicensingDb.query(c, DOMAIN_ROWS, snapshotKey, domain)) {
                    if ("superseded".equals(r.str("state"))) {
                        throw new IllegalStateException("The Licensing snapshot " + snapshotKey + " was superseded for " + r.str("meter_key") + " (domain " + domain
                                + "): preview the period again");
                    }
                    for (Row o : LicensingDb.query(c, APPLIED_ELSEWHERE, r.str("period_key"), domain, r.str("meter_key"), snapshotKey)) {
                        if (o.dec("quantity").compareTo(r.dec("quantity")) != 0) {
                            throw new IllegalStateException("Licensing already applied " + o.dec("quantity").toPlainString() + " of " + r.str("meter_key") + " for domain " + domain
                                    + " in " + r.str("period_key") + ", this snapshot says " + r.dec("quantity").toPlainString() + ": preview the period again");
                        }
                    }
                    newly += LicensingDb.update(c, MARK_APPLIED, now, runUuid, r.lng("id", 0));
                }
            }
            return newly;
        });
    }

    public List<Row> list(String periodKey, Long domainId, String state) {
        return LicensingDb.query(LIST, periodKey, periodKey, domainId, domainId, state, state);
    }
}
