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
package org.apache.cloudstack.halopsa.billing;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.spi.BillingQuantities;
import org.apache.cloudstack.halopsa.spi.SkuKey;

/**
 * {@link BillingQuantities}: the quantities of the latest usable monthly run (preview, approved or applied) for a client, which is the figure the
 * provisioning preview compares an order with.
 */
public class BillingQuantitiesImpl implements BillingQuantities {

    @Override
    public Map<SkuKey, BigDecimal> currentQuantities(long haloClientId) {
        Row run = HaloDb.queryOne("SELECT id FROM cloud.halo_billing_run WHERE kind = 'monthly' AND state IN ('preview','approved','applying','applied','partially_applied') ORDER BY `period` DESC, id DESC LIMIT 1");
        Map<SkuKey, BigDecimal> out = new HashMap<>();
        if (run == null) {
            return out;
        }
        for (Row r : HaloDb.query("SELECT l.sku_map_id, l.halo_item_id, MAX(l.proposed_qty) AS q FROM cloud.halo_billing_line l WHERE l.run_id = ? AND l.halo_client_id = ? "
                + "AND l.line_kind IN ('quantity','metered') GROUP BY l.sku_map_id, l.halo_item_id", run.lng("id"), haloClientId)) {
            out.put(new SkuKey(r.lng("sku_map_id", 0), r.lng("halo_item_id", 0)), (BigDecimal) r.get("q"));
        }
        return out;
    }

    @Override
    public boolean isDefault() {
        return false;
    }
}
