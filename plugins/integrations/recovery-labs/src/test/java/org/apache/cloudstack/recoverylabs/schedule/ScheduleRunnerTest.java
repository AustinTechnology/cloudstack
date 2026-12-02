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
package org.apache.cloudstack.recoverylabs.schedule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.cloudstack.recoverylabs.Harness;
import org.apache.cloudstack.recoverylabs.core.RlModel.HistoryRow;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.junit.Before;
import org.junit.Test;

/** The 60 s tick over the real run control and an in-memory core store (the engine's own harness), with the scheduler's store in memory too. */
public class ScheduleRunnerTest {
    private static final ZoneId PERTH = ZoneId.of("Australia/Perth");
    private Harness h;
    private MemScheduleStore store;
    private ScheduleRunner runner;
    private Schedule s;

    private final ScheduleSettings settings = new ScheduleSettings() {
        @Override
        public ZoneId zone() {
            return PERTH;
        }

        @Override
        public int minIntervalMinutes() {
            return 60;
        }

        @Override
        public boolean customerScheduleEnabled(long domainId) {
            return false;
        }
    };

    @Before
    public void setUp() {
        h = new Harness();
        h.seed("stop_dependents", new String[] {"web", "1", "true"});
        store = new MemScheduleStore();
        runner = new ScheduleRunner(store, h.store, h.control, h.alerts, settings, h.clock);
        s = new Schedule();
        s.jobId = h.job.id;
        s.cron = "0 2 * * *";
        s.windowEndMinutes = 120;
        s.nextFire = CronRules.check(s.cron, PERTH, 60, h.clock.instant());
        store.insert(s);
    }

    /** The clock moves to the schedule's next fire. */
    private void toFire() {
        Instant t = store.find(s.id).nextFire;
        h.clock.advance(Duration.between(h.clock.instant(), t));
    }

    private List<String> skips() {
        return h.store.listHistory("job", h.job.uuid, 100).stream().filter(r -> r.eventType.equals("RUN_SKIPPED")).map(r -> r.description).collect(Collectors.toList());
    }

    private Run lastRun() {
        List<Run> runs = h.store.listRuns(h.job.id, null, 50);
        return runs.isEmpty() ? null : runs.get(0);
    }

    @Test
    public void nothingFiresBeforeTheFireTime() {
        h.clock.advance(Duration.ofHours(16).plusMinutes(59)); // 17:59 UTC = 01:59 AWST
        runner.tick();
        assertNull(lastRun());
        assertEquals(Instant.parse("2026-12-02T18:00:00Z"), store.find(s.id).nextFire);
    }

    @Test
    public void aDueScheduleQueuesAScheduleRunAndMovesOn() {
        toFire();
        runner.tick();
        Run r = lastRun();
        assertEquals("schedule", r.trigger);
        assertEquals("QUEUED", r.phase);
        assertNull("a scheduled run has no user", r.startedBy);
        Schedule after = store.find(s.id);
        assertEquals(Instant.parse("2026-12-03T18:00:00Z"), after.nextFire);
        assertEquals(Instant.parse("2026-12-02T18:00:00Z"), after.lastFire);
        assertEquals(Long.valueOf(r.id), after.lastRunId);
        assertTrue(after.pending);
        runner.tick();
        assertEquals("a second tick does not fire again", 1, h.store.listRuns(h.job.id, null, 50).size());
    }

    @Test
    public void aPausedScheduleDoesNotFire() {
        toFire();
        Schedule p = store.find(s.id);
        p.state = Schedule.PAUSED;
        p.nextFire = null;
        store.saveEdit(p);
        runner.tick();
        assertNull(lastRun());
    }

    @Test
    public void aFireWhileARunIsActiveIsRecordedAsSkipped() {
        h.enqueue(); // a manual run waits in the queue
        toFire();
        runner.tick();
        assertEquals(1, h.store.listRuns(h.job.id, null, 50).size());
        assertEquals(java.util.Collections.singletonList("Skipped (previous run still active)"), skips());
        assertFalse("a skip for an active run is not a capacity miss", store.find(s.id).pending);
        assertEquals(Instant.parse("2026-12-03T18:00:00Z"), store.find(s.id).nextFire);
    }

    @Test
    public void aDisabledJobOrAnOffModeIsRecordedNotQueued() {
        h.job.state = "Disabled";
        h.store.saveJob(h.job);
        toFire();
        runner.tick();
        assertNull(lastRun());
        assertEquals(java.util.Collections.singletonList("Skipped (verification job is disabled)"), skips());

        h.job.state = "Enabled";
        h.store.saveJob(h.job);
        h.settings.mode = "off";
        toFire();
        runner.tick();
        assertNull(lastRun());
        assertTrue(skips().contains("Skipped (Recovery Labs is off (recoverylabs.mode))"));
    }

    @Test
    public void aQueuedRunPastItsWindowIsCancelledAndRecorded() {
        toFire();
        runner.tick();
        h.clock.advance(Duration.ofMinutes(119));
        runner.tick();
        assertEquals("still inside the window", "QUEUED", lastRun().phase);
        h.clock.advance(Duration.ofMinutes(1));
        runner.tick();
        Run r = lastRun();
        assertEquals("DONE", r.phase);
        assertEquals("Cancelled", r.result);
        assertEquals(java.util.Collections.singletonList("Skipped (no capacity)"), skips());
        Schedule after = store.find(s.id);
        assertFalse(after.pending);
        assertEquals(1, after.noCapacitySkips);
        assertFalse("one skip is not an alert", h.alertSent("capacity"));
    }

    @Test
    public void threeNoCapacitySkipsInARowRaiseTheAlertAndEveryThirdAfter() {
        for (int day = 1; day <= 7; day++) {
            toFire();
            runner.tick();
            h.clock.advance(Duration.ofMinutes(121));
            runner.tick();
            assertEquals(day, store.find(s.id).noCapacitySkips);
            boolean expected = day >= 3;
            assertEquals("after skip " + day, expected, h.alertSent("capacity"));
            if (day == 3) {
                assertEquals(1, h.alertsSent.size());
            }
            if (day == 5) {
                assertEquals("skips 4 and 5 do not repeat it", 1, h.alertsSent.size());
            }
        }
        assertEquals("the sixth raises it again, the seventh does not", 2, h.alertsSent.size());
        assertEquals(7, skips().size());
    }

    @Test
    public void aRunThatStartsEndsTheStreak() {
        for (int day = 1; day <= 2; day++) {
            toFire();
            runner.tick();
            h.clock.advance(Duration.ofMinutes(121));
            runner.tick();
        }
        assertEquals(2, store.find(s.id).noCapacitySkips);
        toFire();
        runner.tick();
        h.engine.tick(); // capacity found: the run is admitted and goes through
        runner.tick();
        Schedule after = store.find(s.id);
        assertFalse(after.pending);
        assertEquals(0, after.noCapacitySkips);
        assertEquals("the two earlier skips stay in History", 2, skips().size());
    }

    @Test
    public void aRunCancelledByAnAdminIsNotACapacityMiss() {
        toFire();
        runner.tick();
        Schedule mid = store.find(s.id);
        // two earlier misses, then somebody cancels the queued run by hand
        mid.noCapacitySkips = 2;
        store.insertCopyForTest(mid);
        h.control.cancel(lastRun().id, 1L);
        runner.tick();
        Schedule after = store.find(s.id);
        assertFalse(after.pending);
        assertEquals(2, after.noCapacitySkips);
        assertTrue(skips().isEmpty());
        assertFalse(h.alertSent("capacity"));
    }

    @Test
    public void aFireMissedWhileTheServerWasDownIsRecordedNotReplayed() {
        h.clock.advance(Duration.ofHours(30)); // down since before the 02:00 fire: now 07:00 UTC next day
        runner.tick();
        assertNull("a stale fire does not queue a run an hour after nobody wanted it", lastRun());
        List<String> sk = skips();
        assertEquals(1, sk.size());
        assertTrue(sk.get(0), sk.get(0).startsWith("Skipped (missed: Recovery Labs was not running at 2026-12-03 02:00 AWST"));
        assertEquals(Instant.parse("2026-12-03T18:00:00Z"), store.find(s.id).nextFire);
    }

    @Test
    public void twoServersTickingTogetherFireOnce() {
        toFire();
        List<Schedule> seenByTheOther = store.due(h.clock.instant());
        assertEquals(1, seenByTheOther.size());
        runner.tick();
        new ScheduleRunner(MemScheduleStore.stale(store, seenByTheOther), h.store, h.control, h.alerts, settings, h.clock).tick();
        assertEquals(1, h.store.listRuns(h.job.id, null, 50).size());
        assertTrue(skips().isEmpty());
    }

    @Test
    public void twoServersSettlingTogetherCountTheSkipOnce() {
        toFire();
        runner.tick();
        h.clock.advance(Duration.ofMinutes(121));
        List<Schedule> pendingBefore = store.pending();
        runner.tick();
        // a second server read the pending row before the first one closed it: it finds the run already closed, and the compare-and-set refuses a second count
        ScheduleStore stale = new ScheduleStoreView(store, pendingBefore);
        new ScheduleRunner(stale, h.store, h.control, h.alerts, settings, h.clock).tick();
        assertEquals(1, store.find(s.id).noCapacitySkips);
        assertEquals(1, skips().size());
    }

    @Test
    public void aScheduleWhoseJobIsGoneIsDropped() {
        toFire();
        h.store.deleteJob(h.job.id);
        runner.tick();
        assertNull(store.find(s.id));
    }

    @Test
    public void historyRowsAreOnTheJobAndNameNoCloudStack() {
        toFire();
        runner.tick();
        h.clock.advance(Duration.ofMinutes(121));
        runner.tick();
        for (HistoryRow r : h.store.listHistory("job", h.job.uuid, 100)) {
            assertFalse(r.description, r.description.contains("CloudStack"));
        }
        for (String a : h.alertsSent) {
            assertFalse(a, a.contains("CloudStack"));
        }
    }
}
