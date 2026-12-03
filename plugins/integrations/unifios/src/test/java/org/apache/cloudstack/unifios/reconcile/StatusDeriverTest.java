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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.apache.cloudstack.unifios.core.Status;
import org.apache.cloudstack.unifios.reconcile.StatusDeriver.Inputs;
import org.apache.cloudstack.unifios.reconcile.StatusDeriver.Pf;
import org.junit.Test;

/** The status table of DESIGN 4.5: the first matching row wins. */
public class StatusDeriverTest {
    private static final Instant NOW = Instant.parse("2026-12-02T08:00:00Z");

    /** A healthy, claimed, published controller. Each test breaks one thing. */
    private static Inputs healthy() {
        Inputs in = new Inputs();
        in.now = NOW;
        in.state = "active";
        in.setupState = "completed";
        in.consoleEverAnswered = true;
        in.hasRunBefore = true;
        in.liveReplicas = 1;
        PodView pod = new PodView();
        pod.phase = "Running";
        pod.ready = true;
        in.pod = pod;
        ConsoleState c = new ConsoleState();
        c.connected = true;
        c.isSetup = true;
        c.at = NOW.minusSeconds(60);
        c.version = "5.1.42";
        in.console = c;
        in.runningVersion = "5.1.42";
        return in;
    }

    private static void is(Status want, Inputs in) {
        assertEquals(want, StatusDeriver.derive(in).status);
    }

    @Test
    public void running() {
        is(Status.RUNNING, healthy());
    }

    @Test
    public void deleting() {
        Inputs in = healthy();
        in.state = "deleting";
        is(Status.DELETING, in);
        in.state = "purging";
        is(Status.DELETING, in);
    }

    @Test
    public void retainedIsStopped() {
        Inputs in = healthy();
        in.state = "retained";
        is(Status.STOPPED, in);
    }

    @Test
    public void activeWithZeroReplicasIsStoppedDrift() {
        Inputs in = healthy();
        in.liveReplicas = 0;
        is(Status.STOPPED, in);
    }

    @Test
    public void failedSetupTellsTheCustomerWhyAndWhatToDo() {
        Inputs in = healthy();
        in.setupState = "failed";
        in.setupFailure = "The restore did not finish in time";
        StatusDeriver.Result r = StatusDeriver.derive(in);
        assertEquals(Status.ERROR, r.status);
        assertEquals("Setup didn't complete: The restore did not finish in time. Delete this controller and create it again; "
                + "its name is free again as soon as the delete finishes.", r.detail);
    }

    @Test
    public void errorRows() {
        Inputs in = healthy();
        in.setupState = "failed";
        is(Status.ERROR, in);

        in = healthy();
        in.setupState = "running";
        in.setupStarted = NOW.minus(Duration.ofMinutes(31));
        in.setupTimeout = Duration.ofMinutes(30);
        is(Status.ERROR, in);
        in.setupStarted = NOW.minus(Duration.ofMinutes(29));
        in.state = "creating";
        in.consoleEverAnswered = false;
        is(Status.CREATING, in);

        in = healthy();
        in.pod.waitingReason = "CrashLoopBackOff";
        is(Status.ERROR, in);

        in = healthy();
        in.pod.waitingReason = "ImagePullBackOff";
        in.tracker.observe(in.pod, false, NOW.minus(Duration.ofMinutes(16)));
        is(Status.ERROR, in);

        in = healthy();
        in.tracker.observe(in.pod, true, NOW.minus(Duration.ofMinutes(11)));
        is(Status.ERROR, in);

        in = healthy();
        in.pod.unschedulableReason = "Unschedulable";
        in.tracker.observe(in.pod, false, NOW.minus(Duration.ofMinutes(11)));
        is(Status.ERROR, in);

        in = healthy();
        in.pf = Pf.CONFLICT;
        in.pfDetail = "STUN port conflict: udp 3480 is held by another rule";
        assertEquals("STUN port conflict: udp 3480 is held by another rule", StatusDeriver.derive(in).detail);
        is(Status.ERROR, in);

        in = healthy();
        for (int i = 0; i < 10; i++) {
            in.tracker.applyFailed();
        }
        is(Status.ERROR, in);

        in = healthy();
        in.update = update("rejected", NOW.minusSeconds(10));
        in.pod.ready = false;
        is(Status.ERROR, in);
    }

    @Test
    public void shortLivedBadConditionsAreNotYetErrors() {
        Inputs in = healthy();
        in.pod.waitingReason = "ImagePullBackOff";
        in.tracker.observe(in.pod, false, NOW.minus(Duration.ofMinutes(5)));
        in.pod.ready = false;
        is(Status.STARTING, in);
        in = healthy();
        in.tracker.observe(in.pod, true, NOW.minus(Duration.ofMinutes(5)));
        is(Status.RUNNING, in);
    }

    @Test
    public void creatingShowsTheStep() {
        Inputs in = healthy();
        in.state = "creating";
        in.consoleEverAnswered = false;
        in.hasRunBefore = false;
        in.creatingDetail = "Restoring backup 63%";
        StatusDeriver.Result r = StatusDeriver.derive(in);
        assertEquals(Status.CREATING, r.status);
        assertEquals("Restoring backup 63%", r.detail);
    }

    private static UpdateStatus update(String phase, Instant at) {
        UpdateStatus u = new UpdateStatus();
        u.phase = phase;
        u.version = "5.1.43";
        u.from = "5.1.42";
        u.source = "console";
        u.at = at;
        return u;
    }

    @Test
    public void updatingUntilTheTargetVersionRuns() {
        Inputs in = healthy();
        in.update = update("importing", NOW.minusSeconds(60));
        is(Status.UPDATING, in);
        in.update = update("rolled", NOW.minusSeconds(60));
        is(Status.UPDATING, in);
        in.runningVersion = "5.1.43";
        is(Status.RUNNING, in);
    }

    @Test
    public void anUpdateStuckForHalfAnHourIsDegraded() {
        Inputs in = healthy();
        in.update = update("requested", NOW.minus(Duration.ofMinutes(31)));
        StatusDeriver.Result r = StatusDeriver.derive(in);
        assertEquals(Status.DEGRADED, r.status);
        assertEquals("Update stalled", r.detail);
    }

    @Test
    public void startingAfterARestartOrNodeMove() {
        Inputs in = healthy();
        in.pod.ready = false;
        is(Status.STARTING, in);
        in.pod = null;
        is(Status.STARTING, in);
    }

    @Test
    public void setupRequiredOnlyWhileAClaimIsPending() {
        Inputs in = healthy();
        in.console.isSetup = false;
        is(Status.SETUP_REQUIRED, in);
    }

    @Test
    public void degradedRows() {
        Inputs in = healthy();
        in.console.connected = false;
        is(Status.DEGRADED, in);

        in = healthy();
        in.console.at = NOW.minus(Duration.ofMinutes(16));
        is(Status.DEGRADED, in);

        in = healthy();
        in.informFailures = 3;
        is(Status.DEGRADED, in);
        in.informFailures = 2;
        is(Status.RUNNING, in);

        for (Pf pf : new Pf[] {Pf.MISSING, Pf.FAILING, Pf.NODE_VM_MISSING}) {
            in = healthy();
            in.pf = pf;
            is(Status.DEGRADED, in);
        }
        in = healthy();
        in.pf = Pf.NODE_VM_MISSING;
        in.pfDetail = "STUN: node w1 has no CloudStack VM";
        assertEquals("STUN: node w1 has no CloudStack VM", StatusDeriver.derive(in).detail);

        in = healthy();
        in.aclOk = false;
        is(Status.DEGRADED, in);
    }

    @Test
    public void threeRestartsInAnHourIsDegraded() {
        Inputs in = healthy();
        for (int i = 0; i <= 3; i++) {
            in.pod.restartCount = i;
            in.tracker.observe(in.pod, false, NOW.minus(Duration.ofMinutes(50 - i * 10)));
        }
        assertEquals(3, in.tracker.restartsInLastHour(NOW));
        is(Status.DEGRADED, in);
    }

    @Test
    public void oldRestartsDoNotCount() {
        Tracker t = new Tracker();
        PodView p = new PodView();
        p.restartCount = 0;
        t.observe(p, false, NOW.minus(Duration.ofHours(3)));
        p.restartCount = 9;
        t.observe(p, false, NOW.minus(Duration.ofMinutes(5)));
        assertEquals(0, t.restartsInLastHour(NOW));
    }

    @Test
    public void errorOutranksTheLowerRows() {
        Inputs in = healthy();
        in.pod.waitingReason = "CrashLoopBackOff";
        in.console.connected = false;
        in.pf = Pf.MISSING;
        assertTrue(StatusDeriver.derive(in).status == Status.ERROR);
    }

    @Test
    public void parsingTheSidecarAndUpdaterAnnotations() {
        ConsoleState c = ConsoleState.parse("{\"connected\":true,\"isSetup\":true,\"version\":\"5.1.42\",\"networkVersion\":\"10.6.109\",\"deviceState\":\"ready\","
                + "\"at\":\"2026-12-02T07:55:00Z\"}");
        assertTrue(c.connected && c.isSetup);
        assertEquals("10.6.109", c.networkVersion);
        assertEquals(Instant.parse("2026-12-02T07:55:00Z"), c.at);
        assertEquals(null, ConsoleState.parse("not json"));
        assertEquals(null, ConsoleState.parse(null));
        UpdateStatus u = UpdateStatus.parse("{\"phase\":\"importing\",\"version\":\"5.1.43\",\"from\":\"5.1.42\",\"source\":\"console\",\"at\":\"2026-12-02T07:55:00Z\"}");
        assertTrue(u.inFlight());
        assertEquals("importing: 5.1.42 -> 5.1.43 (console)", u.describe());
        assertEquals("the prototype's free text is not a phase", null, UpdateStatus.parse("rolled 5.1.43"));
    }
}
