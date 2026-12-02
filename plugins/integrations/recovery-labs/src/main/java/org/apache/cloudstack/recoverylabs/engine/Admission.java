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
package org.apache.cloudstack.recoverylabs.engine;

import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;

/**
 * Capacity admission (DESIGN 4.5) as a pure function. A run is admitted only when every limit holds; otherwise it stays QUEUED with the blocking
 * reason shown. A job that can never fit the lab's caps is rejected rather than queued for ever.
 */
public final class Admission {
    private Admission() {
    }

    public static final class Reserve {
        public int vcpu;
        public long ramGb;
        public long diskGb;

        /** Parses {@code vcpu=70,ramgb=124,diskgb=8000}; unknown or malformed parts are ignored. */
        public static Reserve parse(String s) {
            Reserve r = new Reserve();
            if (s == null) {
                return r;
            }
            for (String part : s.split(",")) {
                String[] kv = part.trim().split("=");
                if (kv.length != 2) {
                    continue;
                }
                try {
                    long v = Long.parseLong(kv[1].trim());
                    switch (kv[0].trim().toLowerCase()) {
                        case "vcpu":
                            r.vcpu = (int) v;
                            break;
                        case "ramgb":
                            r.ramGb = v;
                            break;
                        case "diskgb":
                            r.diskGb = v;
                            break;
                        default:
                            break;
                    }
                } catch (NumberFormatException e) {
                    // ignored
                }
            }
            return r;
        }
    }

    /** What the job needs, summed over its VMs ({@code hw_profile}: cores, ram_mb, disk_gb). */
    public static final class Demand {
        public int vms;
        public int vcpu;
        public long ramMb;
        public long diskGb;
    }

    public static final class Limits {
        public int maxConcurrentRuns = 2;
        public double ramFactor = 1.2;
        public Reserve reserve = new Reserve();
        public int labMaxVms;
        public int labMaxVcpu;
        public long labMaxRamGb;
        public long labMaxDiskGb;
        public int labMaxConcurrentRuns = 1;
        public int targetMaxConcurrentRuns = 2;
        public int sourceMaxConcurrentRestores = 2;
    }

    /** Live counts. {@code capacity} is null when the target's real capacity cannot be read. */
    public static final class Snapshot {
        public int running;
        public int runningOnLab;
        public int runningOnTarget;
        public int restoresInFlightOnSource;
        public TargetCapacity capacity;
    }

    public static final class Decision {
        public final boolean admit;
        public final boolean reject;
        public final String reason;

        Decision(boolean admit, boolean reject, String reason) {
            this.admit = admit;
            this.reject = reject;
            this.reason = reason;
        }
    }

    public static Decision decide(Limits l, Demand d, Snapshot s) {
        if (l.labMaxVms > 0 && d.vms > l.labMaxVms) {
            return new Decision(false, true, "Job has " + d.vms + " VMs, the lab allows " + l.labMaxVms);
        }
        if (l.labMaxVcpu > 0 && d.vcpu > l.labMaxVcpu) {
            return new Decision(false, true, "Job needs " + d.vcpu + " vCPU, the lab allows " + l.labMaxVcpu);
        }
        if (l.labMaxRamGb > 0 && d.ramMb > l.labMaxRamGb * 1024) {
            return new Decision(false, true, "Job needs " + d.ramMb / 1024 + " GB RAM, the lab allows " + l.labMaxRamGb);
        }
        if (l.labMaxDiskGb > 0 && d.diskGb > l.labMaxDiskGb) {
            return new Decision(false, true, "Job needs " + d.diskGb + " GB disk, the lab allows " + l.labMaxDiskGb);
        }
        if (s.running >= l.maxConcurrentRuns) {
            return wait("Waiting: " + s.running + " of " + l.maxConcurrentRuns + " runs in progress");
        }
        if (s.runningOnLab >= l.labMaxConcurrentRuns) {
            return wait("Waiting: the lab already runs " + s.runningOnLab + " of " + l.labMaxConcurrentRuns + " allowed runs");
        }
        if (s.runningOnTarget >= l.targetMaxConcurrentRuns) {
            return wait("Waiting: the target already runs " + s.runningOnTarget + " of " + l.targetMaxConcurrentRuns + " allowed runs");
        }
        if (s.restoresInFlightOnSource + d.vms > Math.max(l.sourceMaxConcurrentRestores, 1) && s.restoresInFlightOnSource > 0) {
            return wait("Waiting: the source has " + s.restoresInFlightOnSource + " restores in flight (limit " + l.sourceMaxConcurrentRestores + ")");
        }
        TargetCapacity c = s.capacity;
        if (c != null && c.freeRamMb >= 0) {
            long available = c.freeRamMb - c.runningLabRamMb - l.reserve.ramGb * 1024;
            long needed = (long) Math.ceil(d.ramMb * l.ramFactor);
            if (available < needed) {
                return wait("Waiting: target has " + Math.max(available, 0) / 1024 + " GB RAM free after running labs and the failover reserve, the job needs "
                        + (needed + 1023) / 1024 + " GB");
            }
        }
        if (c != null && c.stagingFreeGb >= 0 && d.diskGb > 0 && c.stagingFreeGb < Math.ceil(d.diskGb * 0.2)) {
            return wait("Waiting: staging has " + c.stagingFreeGb + " GB free, Instant Recovery needs " + (long) Math.ceil(d.diskGb * 0.2) + " GB");
        }
        return new Decision(true, false, "");
    }

    private static Decision wait(String why) {
        return new Decision(false, false, why);
    }
}
