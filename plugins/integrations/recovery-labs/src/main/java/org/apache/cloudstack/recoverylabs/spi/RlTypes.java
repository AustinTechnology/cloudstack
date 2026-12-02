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
package org.apache.cloudstack.recoverylabs.spi;

import java.util.Locale;

/** The enums shared by core and the lanes (DESIGN 3, 4). Database values are the lower-case {@code db()} strings. */
public final class RlTypes {
    private RlTypes() {
    }

    public enum SourceKind {
        VBR, CC_RECOVERY;

        public String db() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static SourceKind parse(String s) {
            if (s == null) {
                return VBR;
            }
            for (SourceKind k : values()) {
                if (k.db().equalsIgnoreCase(s.trim())) {
                    return k;
                }
            }
            throw new IllegalArgumentException("Unknown source kind '" + s + "' (use vbr or cc_recovery)");
        }
    }

    public enum TargetKind {
        PROXMOX, KVM
    }

    public enum BackupPlatform {
        PROXMOX, HYPERV, VMWARE, OTHER;

        /** Maps VBR's {@code platformName} ("ProxmoxVE", "HyperV", "VMware", ...). */
        public static BackupPlatform fromPlatformName(String n) {
            String s = n == null ? "" : n.toLowerCase(Locale.ROOT);
            if (s.contains("proxmox")) {
                return PROXMOX;
            }
            if (s.contains("hyper")) {
                return HYPERV;
            }
            if (s.contains("vmware") || s.contains("vsphere")) {
                return VMWARE;
            }
            return OTHER;
        }
    }

    /**
     * What a run created outside the database. Each kind has a deleter (a {@code ResourceReaper}); the sweeper uses them for leftovers. One lane owns one
     * kind: restore owns veeam_*, pve_vm and rbd_image; sandbox owns verifier_vm (the verifier is a PVE VM of its own kind so two reapers never compete
     * for pve_vm); evidence owns rbd_clone and worker_mount; core owns vlan_lease (released through {@code LabNetwork}).
     */
    public enum ResourceKind {
        VEEAM_IR_SESSION, VEEAM_RESTORE_SESSION, VEEAM_PUBLISH, PVE_VM, VERIFIER_VM, RBD_CLONE, RBD_IMAGE, CS_INSTANCE, VLAN_LEASE, WORKER_MOUNT;

        public String db() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static ResourceKind parse(String s) {
            for (ResourceKind k : values()) {
                if (k.db().equalsIgnoreCase(s)) {
                    return k;
                }
            }
            throw new IllegalArgumentException("Unknown resource kind " + s);
        }
    }

    public enum Phase {
        QUEUED, ADMITTED, PREPARING, RESTORING, ISOLATING, BOOT_GROUP, EVIDENCE, TEARDOWN, REPORTING, DONE;

        public boolean terminal() {
            return this == DONE;
        }
    }

    /** The five run results (DESIGN 3.6). {@code Cancelled} is a result, and it rolls up to Status Completed (rev 2). */
    public enum Result {
        VERIFIED("Verified"), WARNINGS("Verified with warnings"), NOT_VERIFIED("Not verified"), ERROR("Error"), CANCELLED("Cancelled");

        private final String label;

        Result(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Result parse(String label) {
            for (Result r : values()) {
                if (r.label.equals(label)) {
                    return r;
                }
            }
            return null;
        }
    }

    /** The server-derived four-value Status column (DESIGN 4.2, with the precedence rule of rev 2). */
    public enum Status {
        IN_PROGRESS("In Progress"), INPUT_REQUIRED("Input Required"), COMPLETED("Completed"), FAILED("Failed");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum VmState {
        PENDING, RESTORING, RESTORED, ISOLATED, BOOTING, HEALTHY, UNHEALTHY, TIMED_OUT, SKIPPED
    }

    public enum Trigger {
        SCHEDULE, MANUAL, FAILOVER_TEST;

        public String db() {
            return name().toLowerCase(Locale.ROOT);
        }
    }
}
