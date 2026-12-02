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
package org.apache.cloudstack.recoverylabs.reports;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** What a report says, gathered from the database before it is rendered (the renderer is pure and knows no store). */
public final class ReportData {
    private ReportData() {
    }

    public static class Check {
        public String type;
        public boolean required;
        public boolean ran;
        public boolean passed;
        public boolean skipped;
        public String detail;
        public Long millis;
    }

    /** One stored artefact the report names: by key and hash only. {@code found} is false when the evidence row is unknown. */
    public static class Artefact {
        public String id;
        public String name;
        public String key;
        public String sha256;
        public long size;
        public String method;
        public String path;
        public String mtime;
        public Instant captured;
        public boolean found;
        public boolean purged;
    }

    public static class Vm {
        public String name;
        public String state;
        public int bootGroup;
        public boolean required;
        public Instant restorePointTime;
        public Long rpoAgeSec;
        public Integer bootSeconds;
        public final List<Check> checks = new ArrayList<>();
        public String warnings;
        public String error;
        public Artefact screenshot;
        public final List<Artefact> proofs = new ArrayList<>();
    }

    public static class Run {
        public String uuid;
        public String customer;
        public String domain;
        public String job;
        public String lab;
        public String trigger;
        public String result;
        public String status;
        public Instant queued;
        public Instant started;
        public Instant ended;
        public String message;
        public boolean teardownComplete = true;
        public String manifestSha256;
        public String workerPyzSha256;
        public Instant generated;
        public final List<Vm> vms = new ArrayList<>();
    }

    public static class VerifiedVm {
        public String job;
        public String vm;
        public String runUuid;
        public Instant restorePointTime;
        public Long rpoAgeSec;
        public Instant verified;
    }

    public static class NeverVerified {
        public String job;
        public String vm;
        public String reason;
    }

    public static class OpenFailure {
        public String job;
        public String runUuid;
        public String result;
        public Instant when;
        public String message;
    }

    public static class Monthly {
        public String customer;
        public String domain;
        public String period;
        public Instant periodStart;
        public Instant periodEnd;
        public Instant generated;
        public int runs;
        public int verified;
        public int warnings;
        public int notVerified;
        public int errors;
        public int cancelled;
        public final List<VerifiedVm> latestVerified = new ArrayList<>();
        public final List<NeverVerified> neverVerified = new ArrayList<>();
        public final List<NeverVerified> stale = new ArrayList<>();
        public final List<OpenFailure> openFailures = new ArrayList<>();

        /** Verified or verified with warnings, over every run that reached a verdict (cancelled runs are not counted). Null when no run reached one. */
        public Double passRate() {
            int judged = verified + warnings + notVerified + errors;
            return judged == 0 ? null : (verified + warnings) * 100.0 / judged;
        }
    }
}
