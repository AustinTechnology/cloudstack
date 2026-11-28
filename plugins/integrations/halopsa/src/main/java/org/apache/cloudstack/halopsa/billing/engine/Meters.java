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
import java.math.MathContext;
import java.math.RoundingMode;

/** The daily quantity one usage row contributes to one SKU (DESIGN section 7.2). {@code null} = the row does not feed the SKU. */
public final class Meters {
    private static final BigDecimal GIB = BigDecimal.valueOf(1024L * 1024L * 1024L);
    private static final BigDecimal MIB_PER_GIB = BigDecimal.valueOf(1024);
    private static final BigDecimal HOURS_PER_DAY = BigDecimal.valueOf(24);
    private static final MathContext MC = new MathContext(12, RoundingMode.HALF_UP);
    /** Windows Server licensing is per VM with an 8-core minimum (catalogue item 568). */
    public static final BigDecimal DEFAULT_SPLA_MIN = BigDecimal.valueOf(8);

    private Meters() {
    }

    private static BigDecimal share(UsageRow r) {
        return BigDecimal.valueOf(r.getHours()).divide(HOURS_PER_DAY, MC);
    }

    private static BigDecimal gb(Long bytes) {
        return bytes == null ? BigDecimal.ZERO : BigDecimal.valueOf(bytes).divide(GIB, MC);
    }

    private static int vmType(Sku s) {
        return s.getBasis() == Sku.Basis.RUNNING ? UsageRow.RUNNING_VM : UsageRow.ALLOCATED_VM;
    }

    private static boolean filterOk(Sku s, UsageRow r) {
        if (!s.getOfferingUuids().isEmpty() && (r.getOfferingUuid() == null || !s.getOfferingUuids().contains(r.getOfferingUuid()))) {
            return false;
        }
        return s.getHypervisors().isEmpty() || (r.getHypervisor() != null && s.getHypervisors().contains(r.getHypervisor()));
    }

    /**
     * True when the row belongs to the SKU but lacks the CPU or memory the quantity needs (a usage record of a dynamic offering without its values). The
     * quantity is then unknown and must be reported, never counted as zero.
     */
    public static boolean isIncomplete(Sku s, UsageRow r) {
        if (!filterOk(s, r) || r.getUsageType() != vmType(s)) {
            return false;
        }
        switch (s.getSource()) {
            case VCPU:
                return r.getCpu() == null;
            case RAM_GB:
                return r.getMemoryMb() == null;
            case SPLA_VCPU:
                return r.isSpla() && r.getCpu() == null;
            default:
                return false;
        }
    }

    public static BigDecimal quantity(Sku s, UsageRow r) {
        if (!filterOk(s, r)) {
            return null;
        }
        int t = r.getUsageType();
        switch (s.getSource()) {
            case VCPU:
                return t == vmType(s) ? BigDecimal.valueOf(r.getCpu() == null ? 0 : r.getCpu()).multiply(share(r), MC) : null;
            case RAM_GB:
                return t == vmType(s) ? BigDecimal.valueOf(r.getMemoryMb() == null ? 0 : r.getMemoryMb()).divide(MIB_PER_GIB, MC).multiply(share(r), MC) : null;
            case VM_COUNT:
                return t == vmType(s) ? share(r) : null;
            case SPLA_VCPU:
                if (t != vmType(s) || !r.isSpla()) {
                    return null;
                }
                BigDecimal min = s.getMinPerVm() == null ? DEFAULT_SPLA_MIN : s.getMinPerVm();
                BigDecimal cores = BigDecimal.valueOf(r.getCpu() == null ? 0 : r.getCpu());
                return cores.max(min).multiply(share(r), MC);
            case VOLUME_GB:
                return t == UsageRow.VOLUME ? gb(r.getSizeBytes()).multiply(share(r), MC) : null;
            case PUBLIC_IP:
                return t == UsageRow.IP_ADDRESS && !r.isSystem() && !(s.isExcludeSourceNat() && r.isSourceNat()) ? share(r) : null;
            case VPC:
                return t == UsageRow.VPC ? share(r) : null;
            case BACKUP_GB:
                return t == UsageRow.BACKUP ? gb(r.getSizeBytes()).multiply(share(r), MC) : null;
            case VM_SNAPSHOT_GB:
                return t == UsageRow.VM_SNAPSHOT || t == UsageRow.VM_SNAPSHOT_ON_PRIMARY ? gb(r.getSizeBytes()).multiply(share(r), MC) : null;
            case VOLUME_SNAPSHOT_GB:
                return t == UsageRow.SNAPSHOT ? gb(r.getSizeBytes()).multiply(share(r), MC) : null;
            case BANDWIDTH_GB:
                // raw_usage is bytes for the two network types, already a per-day total
                return t == UsageRow.NETWORK_BYTES_SENT || t == UsageRow.NETWORK_BYTES_RECEIVED ? BigDecimal.valueOf(r.getHours()).divide(GIB, MC) : null;
            default:
                return null;
        }
    }

    /** Rounds a quantity as the SKU says: {@code ceil} to a whole number, {@code round2} half-up to two decimals. */
    public static BigDecimal round(Sku s, BigDecimal q) {
        if (s.getRounding() == Sku.Rounding.CEIL) {
            // a few ppm of floating point noise (a 24 h day arriving as 23.999999) must not push a whole number up
            return q.setScale(4, RoundingMode.HALF_UP).setScale(0, RoundingMode.CEILING);
        }
        return q.setScale(2, RoundingMode.HALF_UP);
    }
}
