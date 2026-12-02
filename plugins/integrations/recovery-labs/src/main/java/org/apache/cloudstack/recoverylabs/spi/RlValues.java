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

import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;

/**
 * Value types of the extension interfaces. They are plain, framework-free carriers so a lane's driver can be unit-tested without CloudStack.
 * Public fields keep the lanes' code short; nothing here is persisted directly.
 */
public final class RlValues {
    private RlValues() {
    }

    public static final class Readiness {
        public final boolean ready;
        public final List<String> reasons;

        public Readiness(boolean ready, List<String> reasons) {
            this.ready = ready;
            this.reasons = Collections.unmodifiableList(new ArrayList<>(reasons));
        }

        public static Readiness ok() {
            return new Readiness(true, Collections.emptyList());
        }

        public static Readiness notReady(String... reasons) {
            return new Readiness(false, Arrays.asList(reasons));
        }
    }

    /** A VBR the plugin restores from. The password is decrypted and exists only in memory. */
    public static final class SourceRef {
        public long id;
        public String uuid;
        public String name;
        public SourceKind kind = SourceKind.VBR;
        public String url;
        public String username;
        public String password;
        public String pveExtId;
        public int maxConcurrentRestores = 2;

        @Override
        public String toString() {
            return "SourceRef{" + name + ", " + kind + "}";
        }
    }

    /** A place labs run, owned by the restore lane (table {@code rl_target}); core only sees this view of it. */
    public static final class TargetRef {
        public long id;
        public String uuid;
        public String name;
        public TargetKind kind = TargetKind.PROXMOX;
        public Long clusterId;
        public int maxConcurrentRuns = 2;
        public final Map<String, String> config = new HashMap<>();

        @Override
        public String toString() {
            return "TargetRef{" + name + ", " + kind + "}";
        }
    }

    /** Real capacity of a target (from the hypervisor, not CloudStack allocation), used by admission. Unknown values are -1. */
    public static final class TargetCapacity {
        public long freeRamMb = -1;
        public long runningLabRamMb = 0;
        public long stagingFreeGb = -1;
        public long restoreFreeGb = -1;
        public String detail = "";
    }

    public static final class RestorePointRef {
        public String id;
        public Instant time;
        public String backupObjectId;

        public RestorePointRef(String id, Instant time, String backupObjectId) {
            this.id = id;
            this.time = time;
            this.backupObjectId = backupObjectId;
        }
    }

    /** The job VM as a driver sees it. */
    public static final class VmSpec {
        public long jobVmId;
        public String name;
        public String backupObjectRef;
        public int bootGroup = 1;
        public boolean noAgent;
        public final Map<String, String> hwProfile = new HashMap<>();
        public String testIp;
    }

    public static final class RunRef {
        public final long id;
        public final String uuid;
        public final long jobId;
        public final long domainId;
        public final Long haloClientId;
        public final String trigger;
        public final boolean dryRun;

        public RunRef(long id, String uuid, long jobId, long domainId, Long haloClientId, String trigger, boolean dryRun) {
            this.id = id;
            this.uuid = uuid;
            this.jobId = jobId;
            this.domainId = domainId;
            this.haloClientId = haloClientId;
            this.trigger = trigger;
            this.dryRun = dryRun;
        }

        @Override
        public String toString() {
            return "RunRef{" + id + "}";
        }
    }

    public static final class RestoreRequest {
        public RunRef run;
        public SourceRef source;
        public TargetRef target;
        public VmSpec vm;
        public RestorePointRef point;
        /** {@code rl-<run#>-<vm>}, already truncated to the 40-character Veeam job-name limit. */
        public String labVmName;
        public ResourceLog log;
    }

    /** What a driver needs to find its restore again: a session id and free-form state. Serialisable by the driver, never by core. */
    public static final class RestoreHandle {
        public String driverKey;
        public String sessionId;
        public String vmRef;
        public final Map<String, String> state = new HashMap<>();
    }

    public static final class RestoreStatus {
        public enum State { RUNNING, COMPLETED, FAILED, TIMED_OUT }

        public final State state;
        public final String message;

        public RestoreStatus(State state, String message) {
            this.state = state;
            this.message = message;
        }
    }

    public static final class LabVmRef {
        public String node;
        public String vmid;
        public String name;
        public final List<String> disks = new ArrayList<>();
        public final Map<String, String> attrs = new HashMap<>();
    }

    public static final class VlanLease {
        public final int vlan;
        public final long runId;
        public final Map<String, String> attrs = new HashMap<>();

        public VlanLease(int vlan, long runId) {
            this.vlan = vlan;
            this.runId = runId;
        }
    }

    public static final class VerifierRef {
        public String id;
        public String node;
        public String address;
    }

    /** One check of a job VM. {@code type}: heartbeat, ping, tcp, http, dns, ldap, script (DESIGN 6.3). */
    public static final class CheckSpec {
        public String type;
        public String where = "verifier";
        public boolean required = true;
        public final Map<String, String> params = new HashMap<>();
        public String testIp;
        public String vmName;
        public int timeoutSec = 60;
    }

    public static final class CheckResult {
        public boolean passed;
        public boolean skipped;
        public String detail = "";
        public String output;
        public long millis;

        public static CheckResult pass(String detail) {
            CheckResult r = new CheckResult();
            r.passed = true;
            r.detail = detail;
            return r;
        }

        public static CheckResult fail(String detail) {
            CheckResult r = new CheckResult();
            r.detail = detail;
            return r;
        }

        public static CheckResult skip(String detail) {
            CheckResult r = new CheckResult();
            r.skipped = true;
            r.passed = true;
            r.detail = detail;
            return r;
        }
    }

    /** A file to prove restore with (DESIGN 7.3). */
    public static final class FileSpec {
        public String path;
        public String volumeHint;
        public boolean keepContent;
        public Long minSize;
        public String sha256;
        public String regex;
    }

    /** A captured artefact. For a file proof {@code data} is the first 4 KiB (the whole file only when {@code keepContent}); {@code meta} carries size and hash. */
    public static final class Artefact {
        public String name;
        public String contentType = "application/octet-stream";
        public byte[] data = new byte[0];
        public String sha256;
        public Instant captured = Instant.now();
        public final Map<String, String> meta = new HashMap<>();

        public static String sha256Of(byte[] b) {
            try {
                byte[] d = MessageDigest.getInstance("SHA-256").digest(b);
                StringBuilder sb = new StringBuilder();
                for (byte x : d) {
                    sb.append(String.format("%02x", x));
                }
                return sb.toString();
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        public Artefact withHash() {
            this.sha256 = sha256Of(data);
            return this;
        }

        /** True when the collector could not read the file (BitLocker, ReFS, ...): boot verified, file proof unavailable. */
        public boolean unavailable() {
            return meta.containsKey("unavailable");
        }
    }

    public static final class StoredRef {
        public String id;
        public String key;
        public String sha256;
        public long size;
        public Instant captured;
    }

    /** One {@code rl_resource} row. */
    public static final class ResourceRow {
        public long id;
        public long runId;
        public String kind;
        public String extRef;
        public String state;
        public String detail;
        public Instant created;
    }

    /** A thing a run left behind (or a quarantined lease) that an admin can see and purge (DESIGN 4.6). */
    public static final class OrphanRef {
        public String id;
        public String kind;
        public String extRef;
        public String target;
        public String reason;
        /** True when pool, VMID range, tag and name prefix all match: only then may delete mode remove it. */
        public boolean allMarkers;
        public Instant age;
        public Long runId;
    }
}
