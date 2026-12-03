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
package org.apache.cloudstack.unifios.reconcile;

import java.time.Duration;
import java.time.Instant;

import org.apache.cloudstack.unifios.core.Status;
import org.apache.cloudstack.unifios.setup.SetupFailure;

/** Derives the user-visible status of one controller from what the cycle observed (DESIGN 4.5). The first matching rule wins. */
public final class StatusDeriver {
    static final Duration IMAGE_PULL_LIMIT = Duration.ofMinutes(15);
    static final Duration PVC_PENDING_LIMIT = Duration.ofMinutes(10);
    static final Duration UNSCHEDULABLE_LIMIT = Duration.ofMinutes(10);
    static final Duration UPDATE_STALL = Duration.ofMinutes(30);
    static final Duration HEARTBEAT_LIMIT = Duration.ofMinutes(15);
    static final int APPLY_FAIL_LIMIT = 10;
    static final int INFORM_FAIL_LIMIT = 3;
    static final int RESTART_LIMIT = 3;

    /** The state of the STUN rule for the controller. */
    public enum Pf {
        OK, MISSING, FAILING, NODE_VM_MISSING, CONFLICT
    }

    /** Everything observed for one controller in one cycle. */
    public static final class Inputs {
        public Instant now;
        public String state;
        public String setupState;
        /** Why the setup failed, in plain words, once {@code setupState} is failed. */
        public String setupFailure;
        public Instant setupStarted;
        public Duration setupTimeout = Duration.ofMinutes(30);
        /** The step shown while Creating, for example "Restoring backup 63%". */
        public String creatingDetail;
        public boolean consoleEverAnswered;
        public boolean hasRunBefore;
        public Integer liveReplicas;
        public PodView pod;
        public ConsoleState console;
        public UpdateStatus update;
        /** Console version as last reported, or the pod image tag. */
        public String runningVersion;
        public int informFailures;
        public Pf pf = Pf.OK;
        public String pfDetail;
        public boolean aclOk = true;
        public boolean cluster = true;
        public Tracker tracker = new Tracker();
    }

    /** Status plus its detail text. */
    public static final class Result {
        public final Status status;
        public final String detail;

        Result(Status status, String detail) {
            this.status = status;
            this.detail = detail;
        }

        @Override
        public String toString() {
            return status.label() + (detail == null ? "" : " (" + detail + ")");
        }
    }

    private StatusDeriver() {
    }

    public static Result derive(Inputs in) {
        Instant now = in.now;
        PodView pod = in.pod;
        if ("deleting".equals(in.state) || "purging".equals(in.state)) {
            return new Result(Status.DELETING, null);
        }
        if ("retained".equals(in.state)) {
            return new Result(Status.STOPPED, "Deleted, kept until purge");
        }
        if ("active".equals(in.state) && in.liveReplicas != null && in.liveReplicas == 0) {
            return new Result(Status.STOPPED, "Scaled to zero (corrected this cycle)");
        }
        // ---- Error
        if ("failed".equals(in.setupState)) {
            return new Result(Status.ERROR, SetupFailure.guidance(in.setupFailure));
        }
        if ("running".equals(in.setupState) && in.setupStarted != null && Duration.between(in.setupStarted, now).compareTo(in.setupTimeout) > 0) {
            return new Result(Status.ERROR, SetupFailure.guidance("The setup took too long"));
        }
        if (pod != null && "CrashLoopBackOff".equals(pod.waitingReason)) {
            return new Result(Status.ERROR, "The console is crash-looping");
        }
        if (pod != null && ("ImagePullBackOff".equals(pod.waitingReason) || "ErrImagePull".equals(pod.waitingReason))
                && longerThan(in.tracker.imagePullSince, now, IMAGE_PULL_LIMIT)) {
            return new Result(Status.ERROR, "Cannot pull the image");
        }
        if (longerThan(in.tracker.pvcPendingSince, now, PVC_PENDING_LIMIT)) {
            return new Result(Status.ERROR, "The data volume is still pending");
        }
        if (pod != null && longerThan(in.tracker.unschedulableSince, now, UNSCHEDULABLE_LIMIT)) {
            return new Result(Status.ERROR, "The pod cannot be scheduled");
        }
        if (in.pf == Pf.CONFLICT) {
            return new Result(Status.ERROR, in.pfDetail == null ? "STUN port conflict" : in.pfDetail);
        }
        if (in.tracker.applyFailures >= APPLY_FAIL_LIMIT) {
            return new Result(Status.ERROR, "Applying the Kubernetes objects keeps failing");
        }
        if (in.update != null && "rejected".equals(in.update.phase) && (pod == null || !pod.ready)) {
            return new Result(Status.ERROR, "Update rejected: " + (in.update.detail == null ? "" : in.update.detail));
        }
        // ---- Creating
        if ("creating".equals(in.state) && !in.consoleEverAnswered) {
            return new Result(Status.CREATING, in.creatingDetail == null ? "Creating" : in.creatingDetail);
        }
        // ---- Updating, and a stalled update
        if (in.update != null && in.update.inFlight() && !updateDone(in)) {
            if (in.update.at != null && Duration.between(in.update.at, now).compareTo(UPDATE_STALL) > 0) {
                return new Result(Status.DEGRADED, "Update stalled");
            }
            return new Result(Status.UPDATING, in.update.describe());
        }
        // ---- Starting
        if (pod == null || !pod.ready) {
            if (in.hasRunBefore || "active".equals(in.state)) {
                return new Result(Status.STARTING, pod == null ? "Waiting for the pod" : "Waiting for the console to become ready");
            }
            return new Result(Status.CREATING, in.creatingDetail == null ? "Starting" : in.creatingDetail);
        }
        if (in.console == null && in.hasRunBefore && !in.consoleEverAnswered) {
            return new Result(Status.STARTING, "The console is not answering yet");
        }
        // ---- Setup required
        if (in.console != null && !in.console.isSetup) {
            return new Result(Status.SETUP_REQUIRED, "Waiting for the platform to claim the console");
        }
        // ---- Degraded
        if (in.console != null && !in.console.connected) {
            return new Result(Status.DEGRADED, "The console sidecar is disconnected");
        }
        if (in.console != null && in.console.at != null && Duration.between(in.console.at, now).compareTo(HEARTBEAT_LIMIT) > 0) {
            return new Result(Status.DEGRADED, "No heartbeat from the console sidecar for 15 minutes");
        }
        if (in.informFailures >= INFORM_FAIL_LIMIT) {
            return new Result(Status.DEGRADED, "The inform URL is not answering");
        }
        if (in.pf != Pf.OK) {
            return new Result(Status.DEGRADED, in.pfDetail != null ? in.pfDetail : pfText(in.pf));
        }
        if (in.tracker.restartsInLastHour(now) >= RESTART_LIMIT) {
            return new Result(Status.DEGRADED, "The console restarted " + in.tracker.restartsInLastHour(now) + " times in an hour");
        }
        if (!in.aclOk) {
            return new Result(Status.DEGRADED, "The cluster tier is missing the STUN ACL rule");
        }
        return new Result(Status.RUNNING, null);
    }

    private static boolean updateDone(Inputs in) {
        return in.update.version != null && in.update.version.equals(in.runningVersion) && "rolled".equals(in.update.phase) && in.pod != null && in.pod.ready;
    }

    private static String pfText(Pf pf) {
        switch (pf) {
            case MISSING:
                return "The STUN forwarding rule is missing";
            case FAILING:
                return "Applying the STUN forwarding rule keeps failing";
            case NODE_VM_MISSING:
                return "The pod's node has no CloudStack VM";
            default:
                return "STUN forwarding problem";
        }
    }

    private static boolean longerThan(Instant since, Instant now, Duration limit) {
        return since != null && Duration.between(since, now).compareTo(limit) > 0;
    }
}
