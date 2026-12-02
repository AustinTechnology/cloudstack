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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.engine.PeriodQuantities;
import org.apache.cloudstack.licensing.engine.UsageManager.ProductPeriod;

/**
 * Turns the period results of {@code UsageManager.periodResults(.., BILL, ..)} into billing quantities (DESIGN 9.2). Pure: no database, no clock.
 * A product without a meter or not billable is skipped, a quantity is divided by the product's {@code meter_divisor} and rounded up, and products
 * that share one meter are added after their own rounding. Zero quantities are left out (HaloPSA treats a claimed line without a row as 0).
 */
public final class MeterQuantities {

    /** One domain's quantity of one meter, before ({@link #raw}) and after the divisor. */
    public static final class Qty {
        public final long domainId;
        public final String meterKey;
        public final BigDecimal raw;
        public final BigDecimal quantity;

        Qty(long domainId, String meterKey, BigDecimal raw, BigDecimal quantity) {
            this.domainId = domainId;
            this.meterKey = meterKey;
            this.raw = raw;
            this.quantity = quantity;
        }
    }

    private MeterQuantities() {
    }

    /** Divisor and round-up exactly as DESIGN 9.2 and the parity script do. */
    public static BigDecimal metered(BigDecimal raw, int divisor) {
        if (raw == null || raw.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return raw.divide(BigDecimal.valueOf(Math.max(divisor, 1)), 0, RoundingMode.CEILING);
    }

    public static List<Qty> compute(List<ProductPeriod> results) {
        Map<String, Map<Long, BigDecimal[]>> byMeter = new TreeMap<>();
        for (ProductPeriod pp : results) {
            Product p = pp.product;
            if (!p.billable || p.meterKey == null) {
                continue;
            }
            Map<Long, BigDecimal[]> perDomain = byMeter.computeIfAbsent(p.meterKey, k -> new TreeMap<>());
            for (Map.Entry<Long, PeriodQuantities.Result> e : pp.byDomain.entrySet()) {
                if (e.getKey() == PeriodQuantities.AUSTIN) {
                    continue;
                }
                BigDecimal raw = e.getValue().quantity;
                BigDecimal q = metered(raw, p.meterDivisor);
                BigDecimal[] sum = perDomain.computeIfAbsent(e.getKey(), k -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
                sum[0] = sum[0].add(raw);
                sum[1] = sum[1].add(q);
            }
        }
        List<Qty> out = new ArrayList<>();
        for (Map.Entry<String, Map<Long, BigDecimal[]>> m : byMeter.entrySet()) {
            for (Map.Entry<Long, BigDecimal[]> d : m.getValue().entrySet()) {
                if (d.getValue()[1].signum() > 0) {
                    out.add(new Qty(d.getKey(), m.getKey(), d.getValue()[0], d.getValue()[1]));
                }
            }
        }
        out.sort(Comparator.<Qty>comparingLong(q -> q.domainId).thenComparing(q -> q.meterKey));
        return out;
    }

    /** The key of exactly this selection: same period and same rows give the same key, so a repeated read is the same snapshot. */
    public static String snapshotKey(String periodKey, List<Qty> rows) {
        StringBuilder sb = new StringBuilder();
        for (Qty q : rows) {
            sb.append(q.domainId).append('|').append(q.meterKey).append('|').append(q.quantity.toPlainString()).append('\n');
        }
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                hex.append(String.format("%02x", d[i]));
            }
            return "lic:" + periodKey + ":" + hex;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** True when the key is the one of a read that found nothing to bill (such a snapshot stores no rows). */
    public static boolean isEmptyKey(String periodKey, String snapshotKey) {
        return snapshotKey != null && snapshotKey.equals(snapshotKey(periodKey, new ArrayList<Qty>()));
    }

    /** The period part of a key made by {@link #snapshotKey}, or null for another shape. */
    public static String periodOfKey(String snapshotKey) {
        if (snapshotKey == null || !snapshotKey.startsWith("lic:")) {
            return null;
        }
        int end = snapshotKey.lastIndexOf(':');
        return end > 4 ? snapshotKey.substring(4, end) : null;
    }
}
