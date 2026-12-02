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
import java.util.ArrayDeque;
import java.util.Deque;

/** Per-controller memory the status rules need across cycles: when a bad condition was first seen, and a one-hour restart history. */
public final class Tracker {
    Instant imagePullSince;
    Instant pvcPendingSince;
    Instant unschedulableSince;
    int applyFailures;
    private final Deque<long[]> restarts = new ArrayDeque<>();

    /** Updates the since-times from this cycle's observation. */
    public void observe(PodView pod, boolean pvcPending, Instant now) {
        boolean pulling = pod != null && ("ImagePullBackOff".equals(pod.waitingReason) || "ErrImagePull".equals(pod.waitingReason));
        imagePullSince = pulling ? (imagePullSince == null ? now : imagePullSince) : null;
        pvcPendingSince = pvcPending ? (pvcPendingSince == null ? now : pvcPendingSince) : null;
        boolean unsched = pod != null && "Unschedulable".equals(pod.unschedulableReason);
        unschedulableSince = unsched ? (unschedulableSince == null ? now : unschedulableSince) : null;
        if (pod != null) {
            restarts.addLast(new long[] {now.toEpochMilli(), pod.restartCount});
            while (!restarts.isEmpty() && restarts.peekFirst()[0] < now.minus(Duration.ofHours(1)).toEpochMilli()) {
                restarts.removeFirst();
            }
        }
    }

    public void applyFailed() {
        applyFailures++;
    }

    public void applySucceeded() {
        applyFailures = 0;
    }

    /** How much the restart count rose over the last hour. */
    public int restartsInLastHour(Instant now) {
        if (restarts.isEmpty()) {
            return 0;
        }
        long cut = now.minus(Duration.ofHours(1)).toEpochMilli();
        long min = Long.MAX_VALUE;
        long max = 0;
        for (long[] r : restarts) {
            if (r[0] >= cut) {
                min = Math.min(min, r[1]);
                max = Math.max(max, r[1]);
            }
        }
        return min == Long.MAX_VALUE ? 0 : (int) Math.max(0, max - min);
    }
}
