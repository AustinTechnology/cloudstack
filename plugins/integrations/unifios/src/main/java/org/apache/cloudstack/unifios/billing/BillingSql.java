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

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** Every statement of the billing lane, so the EXPLAIN audit can extract them all. Bound parameters only. Reads of CloudStack tables are read only. */
public final class BillingSql {
    private static final String C = "`cloud`.";

    public static final String SNAP_FIND = "SELECT snapshot_key, period_key, period_from, period_to, applied_run_uuid, applied_at, domain_ids FROM " + C + "`uos_billing_snapshot` WHERE snapshot_key = ?";
    public static final String SNAP_INSERT = "INSERT IGNORE INTO " + C + "`uos_billing_snapshot` (snapshot_key, period_key, period_from, period_to, rows_json, created) VALUES (?, ?, ?, ?, ?, UTC_TIMESTAMP())";
    public static final String SNAP_APPLY = "UPDATE " + C + "`uos_billing_snapshot` SET applied_run_uuid = COALESCE(applied_run_uuid, ?), applied_at = COALESCE(applied_at, UTC_TIMESTAMP()), domain_ids = ? WHERE snapshot_key = ?";
    public static final String CS_DOMAIN = "SELECT id, uuid, name FROM " + C + "`domain` WHERE id = ?";
    /** The HaloPSA mapping of a domain that overlaps the period (newest first). Table owned by the HaloPSA module; absent when it is not installed. */
    public static final String CS_HALO_MAPPING = "SELECT halo_client_id, service_class, billable FROM " + C + "`halo_customer_mapping` WHERE scope = 'domain' AND domain_id = ? AND voided = 0 "
            + "AND valid_from < ? AND (valid_to IS NULL OR valid_to > ?) ORDER BY valid_from DESC LIMIT 1";

    private BillingSql() {
    }

    public static List<String> all() {
        List<String> out = new ArrayList<>();
        for (Field f : BillingSql.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && Modifier.isPublic(f.getModifiers()) && f.getType() == String.class) {
                try {
                    out.add((String) f.get(null));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return out;
    }
}
