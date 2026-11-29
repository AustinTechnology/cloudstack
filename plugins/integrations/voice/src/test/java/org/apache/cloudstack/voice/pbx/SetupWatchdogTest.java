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
package org.apache.cloudstack.voice.pbx;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.time.Instant;

import org.apache.cloudstack.voice.pbx.PbxFakes.Alerts;
import org.apache.cloudstack.voice.pbx.PbxFakes.Clock;
import org.apache.cloudstack.voice.pbx.PbxFakes.Guard;
import org.apache.cloudstack.voice.pbx.PbxFakes.History;
import org.apache.cloudstack.voice.pbx.PbxFakes.Repo;
import org.apache.cloudstack.voice.pbx.PbxFakes.Vms;
import org.apache.cloudstack.voice.spi.Mode;
import org.junit.Before;
import org.junit.Test;

/** The watchdog's signal and clock (DESIGN 7.2): stop a PSE still in setup 60 minutes after it started running, and only that. */
public class SetupWatchdogTest {
    private Repo repo;
    private Vms vms;
    private Guard guard;
    private History history;
    private Alerts alerts;
    private Clock clock;
    private SetupWatchdog dog;
    private final java.util.List<String> events = new java.util.ArrayList<>();
    private int minutes = 60;
    private Instant since = Instant.ofEpochMilli(0);

    @Before
    public void setUp() {
        repo = new Repo();
        vms = new Vms();
        guard = new Guard();
        history = new History();
        alerts = new Alerts();
        clock = new Clock();
        dog = new SetupWatchdog(repo, vms, guard, history, alerts, (type, description, ok) -> events.add(type + " " + ok), () -> minutes, () -> since, clock::instant);
    }

    private void minutesPass(int m) {
        clock.now += m * 60_000L;
        dog.tick();
    }

    @Test
    public void stopsAPseStillInSetupAfterAnHourAndNotBefore() {
        PbxRow r = repo.add("PBX1", "vm-1", PbxRow.PENDING);
        vms.vm("vm-1", "Running", "10.0.0.1");
        dog.tick();
        assertEquals("the clock starts at the first Running observation", clock.instant(), r.runningSince);
        minutesPass(55);
        assertTrue(vms.stopped.isEmpty());
        minutesPass(5);
        assertEquals(java.util.Arrays.asList("vm-1"), vms.stopped);
        assertEquals(PbxRow.STOPPED, r.setupState);
        assertEquals(clock.instant(), r.watchdogStopped);
        assertNull(r.runningSince);
        assertEquals(java.util.Arrays.asList("VOICE.PBX.WATCHDOG.STOP true"), events);
        assertEquals(1, alerts.raised.size());
        assertTrue(history.all(), history.all().contains("pbx/VOICE.PBX.WATCHDOG.STOP"));
    }

    @Test
    public void aCompletedPbxIsNeverStopped() {
        repo.add("PBX1", "vm-1", PbxRow.COMPLETED);
        repo.add("Registered", "vm-2", PbxRow.NONE);
        vms.vm("vm-1", "Running", "10.0.0.1");
        vms.vm("vm-2", "Running", "10.0.0.2");
        dog.tick();
        minutesPass(600);
        assertTrue(vms.stopped.isEmpty());
    }

    @Test
    public void theClockRestartsWhenTheVmWasNotRunning() {
        PbxRow r = repo.add("PBX1", "vm-1", PbxRow.RUNNING);
        vms.vm("vm-1", "Running", "10.0.0.1");
        dog.tick();
        minutesPass(50);
        vms.vm("vm-1", "Stopped", null);
        minutesPass(5);
        assertNull(r.runningSince);
        vms.vm("vm-1", "Running", "10.0.0.1");
        dog.tick();
        minutesPass(59);
        assertTrue("an hour of running is counted from the new start", vms.stopped.isEmpty());
        minutesPass(1);
        assertEquals(1, vms.stopped.size());
    }

    @Test
    public void aVmStartedAgainAfterTheStopIsWatchedAgain() {
        PbxRow r = repo.add("PBX1", "vm-1", PbxRow.STOPPED);
        vms.vm("vm-1", "Running", "10.0.0.1");
        dog.tick();
        assertEquals(clock.instant(), r.runningSince);
        minutesPass(60);
        assertEquals(1, vms.stopped.size());
    }

    @Test
    public void aPseDeployedByHandWithNoRowIsStoppedButOnlyIfCreatedAfterTheCutOff() {
        PbxFakes.Vms.Vm fresh = vms.vm("loose-1", "Running", "10.0.0.5");
        fresh.created = Instant.ofEpochMilli(5000);
        vms.untracked.add(fresh);
        PbxFakes.Vms.Vm old = vms.vm("old-1", "Running", "10.0.0.6");
        old.created = Instant.ofEpochMilli(-5000);
        vms.untracked.add(old);
        dog.tick();
        minutesPass(60);
        assertEquals(java.util.Arrays.asList("loose-1"), vms.stopped);
        assertTrue(history.all(), history.all().contains("vm/VOICE.PBX.WATCHDOG.STOP"));
        since = null;
        PbxFakes.Vms.Vm another = vms.vm("loose-2", "Running", "10.0.0.7");
        another.created = Instant.ofEpochMilli(9000);
        vms.untracked.add(another);
        dog.tick();
        minutesPass(120);
        assertEquals("with no cut-off set nothing without a row is watched", 1, vms.stopped.size());
    }

    @Test
    public void aRowTrackedVmIsNotAlsoTreatedAsLoose() {
        repo.add("PBX1", "vm-1", PbxRow.COMPLETED);
        PbxFakes.Vms.Vm v = vms.vm("vm-1", "Running", "10.0.0.1");
        v.created = Instant.ofEpochMilli(5000);
        vms.untracked.add(v);
        dog.tick();
        minutesPass(300);
        assertTrue(vms.stopped.isEmpty());
    }

    @Test
    public void dryRunOnlyAlertsOnceAndOffDoesNothing() {
        PbxRow r = repo.add("PBX1", "vm-1", PbxRow.PENDING);
        vms.vm("vm-1", "Running", "10.0.0.1");
        guard.mode = Mode.DRYRUN;
        dog.tick();
        minutesPass(60);
        minutesPass(5);
        assertTrue(vms.stopped.isEmpty());
        assertEquals(1, alerts.raised.size());
        assertEquals(PbxRow.PENDING, r.setupState);
        guard.mode = Mode.OFF;
        minutesPass(30);
        assertTrue(vms.stopped.isEmpty());
        guard.mode = Mode.LIVE;
        minutes = 0;
        minutesPass(30);
        assertTrue("0 minutes disables the watchdog", vms.stopped.isEmpty());
    }

    @Test
    public void aFailedStopIsAlertedAndRetried() {
        PbxRow r = repo.add("PBX1", "vm-1", PbxRow.PENDING);
        vms.vm("vm-1", "Running", "10.0.0.1");
        vms.stopFailure = new IllegalStateException("host down");
        dog.tick();
        minutesPass(60);
        assertEquals(PbxRow.PENDING, r.setupState);
        assertEquals(1, alerts.raised.size());
        assertEquals(java.util.Arrays.asList("VOICE.PBX.WATCHDOG.STOP false"), events);
        vms.stopFailure = null;
        minutesPass(5);
        assertEquals(1, vms.stopped.size());
        assertEquals(PbxRow.STOPPED, r.setupState);
    }

    @Test
    public void theCountdownTheListShows() {
        PbxRow r = repo.add("PBX1", "vm-1", PbxRow.PENDING);
        Instant now = clock.instant();
        assertEquals(Integer.valueOf(60), SetupWatchdog.minutesLeft(r, 60, now));
        r.runningSince = now.minus(Duration.ofMinutes(37));
        assertEquals(Integer.valueOf(23), SetupWatchdog.minutesLeft(r, 60, now));
        r.runningSince = now.minus(Duration.ofMinutes(90));
        assertEquals(Integer.valueOf(0), SetupWatchdog.minutesLeft(r, 60, now));
        r.setupState = PbxRow.COMPLETED;
        assertNull(SetupWatchdog.minutesLeft(r, 60, now));
        r.setupState = PbxRow.PENDING;
        assertNull(SetupWatchdog.minutesLeft(r, 0, now));
        assertFalse(r.inSetup() && "3cx".equals(r.kind));
    }
}
