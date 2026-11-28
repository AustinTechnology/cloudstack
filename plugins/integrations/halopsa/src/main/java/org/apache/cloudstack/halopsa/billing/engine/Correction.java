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
package org.apache.cloudstack.halopsa.billing.engine;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.Kind;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine.State;

/**
 * Correction run (DESIGN 7.6): the new result minus what the earlier applied run produced for the same period. Corrections and credits are never
 * written to generated invoices, so every line is {@code manual}.
 */
public final class Correction {
    private Correction() {
    }

    /** One applied quantity of the earlier run. */
    public static class Applied {
        private final long lineId;
        private final long haloClientId;
        private final long skuMapId;
        private final long itemId;
        private final BigDecimal qty;

        public Applied(long lineId, long haloClientId, long skuMapId, long itemId, BigDecimal qty) {
            this.lineId = lineId;
            this.haloClientId = haloClientId;
            this.skuMapId = skuMapId;
            this.itemId = itemId;
            this.qty = qty;
        }

        public long getLineId() {
            return lineId;
        }

        public long getHaloClientId() {
            return haloClientId;
        }

        public long getSkuMapId() {
            return skuMapId;
        }

        public long getItemId() {
            return itemId;
        }

        public BigDecimal getQty() {
            return qty;
        }
    }

    public static List<PlannedLine> diff(List<Applied> applied, List<ClientSkuQty> now, Map<Long, String> clientNames) {
        Map<String, Applied> prior = new HashMap<>();
        for (Applied a : applied) {
            prior.put(a.getHaloClientId() + ":" + a.getSkuMapId(), a);
        }
        List<PlannedLine> out = new ArrayList<>();
        for (ClientSkuQty q : now) {
            String k = q.getHaloClientId() + ":" + q.getSku().getId();
            Applied a = prior.remove(k);
            BigDecimal before = a == null ? BigDecimal.ZERO : a.getQty();
            add(out, q.getHaloClientId(), q.getHaloClientName(), q.getSku().getId(), q.getSku().getHaloItemId(), a, before, q.getProposedQty(), q.getRawQty());
        }
        for (Applied a : prior.values()) {
            add(out, a.getHaloClientId(), clientNames.get(a.getHaloClientId()), a.getSkuMapId(), a.getItemId(), a, a.getQty(), BigDecimal.ZERO, BigDecimal.ZERO);
        }
        return out;
    }

    private static void add(List<PlannedLine> out, long client, String name, long sku, long item, Applied a, BigDecimal before, BigDecimal after, BigDecimal raw) {
        BigDecimal delta = after.subtract(before);
        if (delta.signum() == 0) {
            return;
        }
        out.add(new PlannedLine().setHaloClientId(client).setHaloClientName(name).setItemId(item).setSkuMapId(sku).setKind(Kind.CORRECTION).setRawQty(raw).setHaloQty(before)
                .setProposedQty(delta).setCorrectionOfLineId(a == null ? null : a.getLineId()).setState(State.MANUAL)
                .setNote("applied " + before.stripTrailingZeros().toPlainString() + ", now " + after.stripTrailingZeros().toPlainString() + ": enter the difference in Halo by hand"));
    }
}
