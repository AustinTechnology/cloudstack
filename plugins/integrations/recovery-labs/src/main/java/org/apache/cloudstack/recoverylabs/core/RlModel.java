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
package org.apache.cloudstack.recoverylabs.core;

import java.time.Instant;

/** The rows of the core tables as plain objects (DESIGN 3). Lane tables have their own types. */
public final class RlModel {
    private RlModel() {
    }

    public static class Source {
        public long id;
        public String uuid;
        public String name;
        public String kind = "vbr";
        public String url;
        public String username;
        public String passwordEnc;
        public String pveExtId;
        public boolean vspc;
        public int maxConcurrentRestores = 2;
        public String ccSite;
        public String copyMethod;
        public Instant copyRefreshed;
        public String readiness = "Unknown";
        public String readinessDetail;
        public Instant lastTested;
        public Instant created;
    }

    public static class Lab {
        public long id;
        public String uuid;
        public String name;
        public Long targetId;
        public String networkTemplate = "isolated";
        public int maxVms = 10;
        public int maxVcpu = 16;
        public int maxRamGb = 64;
        public int maxDiskGb = 2000;
        public int maxConcurrentRuns = 1;
        public String nodeAffinity;
        public String verifier;
        public Instant created;
    }

    public static class Job {
        public long id;
        public String uuid;
        public String name;
        public long domainId;
        public Long haloClientId;
        public long sourceId;
        public long labId;
        public String restorePointPolicy = "latest";
        public int maxRpAgeHours = 48;
        public String failurePolicy = "stop_dependents";
        public String haloNotes = "on_failure";
        public Integer retentionDays;
        public String state = "Enabled";
        public Instant created;
    }

    public static class JobVm {
        public long id;
        public String uuid;
        public long jobId;
        public String name;
        public String backupObjectRef;
        public int bootGroup = 1;
        public String dependsOn;
        public boolean required = true;
        public boolean noAgent;
        public String hwProfile;
        public String testIp;
        public Integer bootTimeoutMin;
        public String checks;
        public String evidence;
    }

    public static class Run {
        public long id;
        public String uuid;
        public long jobId;
        public long domainId;
        public Long haloClientId;
        public String trigger = "manual";
        public Long startedBy;
        public String phase = "QUEUED";
        public String status = "In Progress";
        public String result;
        public Integer vlan;
        public String worker;
        public String verifierRef;
        public Instant queued;
        public Instant started;
        public Instant ended;
        public Long msid;
        public Instant leaseUntil;
        public Instant deadline;
        public String manifestSha256;
        public boolean dryRun;
        /** A restore point policy that overrides the job's for this run (manual runs only), or null. */
        public String policy;
        public boolean cancelRequested;
        public boolean teardownIncomplete;
        public boolean released;
        public String queueReason;
        public String message;
    }

    public static class RunVm {
        public long id;
        public String uuid;
        public long runId;
        public long jobVmId;
        public String name;
        public int bootGroup = 1;
        public boolean required = true;
        public String rpId;
        public Instant rpTime;
        public Long rpoAgeSec;
        public String restoreSessionId;
        public String labVmid;
        public String labNode;
        public String state = "PENDING";
        public String checksJson;
        public String screenshotEvidenceId;
        public String fileEvidenceIds;
        public Integer bootSeconds;
        public String warnings;
        public String error;
    }

    public static class HistoryRow {
        public long id;
        public String uuid;
        public String resourceType;
        public String resourceUuid;
        public String eventType;
        public String description;
        public Long userId;
        public Instant created;
    }
}
