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

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The setup-wizard watchdog (DESIGN 7.2, D18). An unconfigured PSE answers {@code initial_setup} to anyone, so a PSE that is still in its wizard
 * one hour after it started is stopped through CloudStack.
 *
 * <p><b>"Still in setup" signal: CloudStack state, not the device.</b> A PBX is in setup until this plugin has recorded a successful
 * {@code initial_setup} plus a working {@code get_token} ({@code voice_pbx.setup_state = completed}), or an administrator registered API
 * credentials for it. Candidates are (1) rows of {@code kind=yeastar_pse} with a VM whose {@code setup_state} is pending, running, failed or
 * stopped_by_watchdog (the last one only matters once an administrator has started the VM again), and (2) Running VMs from a template carrying
 * {@code voice.pbx.template=yeastar_pse}, created after {@code voice.pbx.watchdog.since}, that no row tracks. The clock is the first time the
 * watchdog saw the VM Running and restarts whenever it sees the VM not Running. No call is made to the PBX.</p>
 */
public class SetupWatchdog {
    private static final Logger LOG = LogManager.getLogger(SetupWatchdog.class);

    /** Writes the stock-looking {@code VOICE.PBX.WATCHDOG.STOP} event (the manager supplies a system-user implementation). */
    public interface EventSink {
        void event(String type, String description, boolean ok);
    }

    private final PbxRepo repo;
    private final VmGateway vms;
    private final WriteGuard guard;
    private final HistoryService history;
    private final VoiceAlerts alerts;
    private final EventSink events;
    private final IntSupplier minutes;
    private final Supplier<Instant> since;
    private final Supplier<Instant> clock;
    /** First Running observation of VMs that have no row (lost on a restart, as designed). */
    private final Map<String, Instant> untrackedSince = new HashMap<>();
    private final Set<String> dryRunNoticeSent = new HashSet<>();

    public SetupWatchdog(PbxRepo repo, VmGateway vms, WriteGuard guard, HistoryService history, VoiceAlerts alerts, EventSink events, IntSupplier minutes,
            Supplier<Instant> since, Supplier<Instant> clock) {
        this.repo = repo;
        this.vms = vms;
        this.guard = guard;
        this.history = history;
        this.alerts = alerts;
        this.events = events;
        this.minutes = minutes;
        this.since = since;
        this.clock = clock;
    }

    /** One check; the scheduler runs it every five minutes under a GlobalLock. */
    public synchronized void tick() {
        int limit = minutes.getAsInt();
        Mode mode = guard.mode(Area.PBX);
        if (limit <= 0 || mode == Mode.OFF) {
            return;
        }
        Instant now = clock.get();
        Duration allowed = Duration.ofMinutes(limit);
        Set<String> tracked = new HashSet<>();
        for (PbxRow r : repo.all()) {
            if (r.vmUuid != null) {
                tracked.add(r.vmUuid);
            }
        }
        for (PbxRow r : repo.setupCandidates()) {
            try {
                checkRow(r, now, allowed, mode, limit);
            } catch (RuntimeException e) {
                LOG.warn("Setup-wizard watchdog could not check PBX {}: {}", r.name, e.getMessage());
            }
        }
        List<VmGateway.Vm> loose = vms.untrackedPseVms(since.get(), tracked);
        Set<String> seen = new HashSet<>();
        for (VmGateway.Vm vm : loose) {
            seen.add(vm.uuid);
            Instant first = untrackedSince.computeIfAbsent(vm.uuid, k -> now);
            if (!first.plus(allowed).isAfter(now)) {
                try {
                    stop(vm.uuid, vm.name, null, mode, limit);
                } catch (RuntimeException e) {
                    LOG.warn("Setup-wizard watchdog could not stop VM {}: {}", vm.name, e.getMessage());
                }
            }
        }
        untrackedSince.keySet().retainAll(seen);
    }

    private void checkRow(PbxRow r, Instant now, Duration allowed, Mode mode, int limit) {
        VmGateway.Vm vm = vms.find(r.vmUuid);
        if (vm == null || !vm.running()) {
            if (r.runningSince != null) {
                repo.setRunningSince(r.uuid, null);
            }
            dryRunNoticeSent.remove(r.vmUuid);
            return;
        }
        if (r.runningSince == null) {
            repo.setRunningSince(r.uuid, now);
            return;
        }
        if (!r.runningSince.plus(allowed).isAfter(now)) {
            stop(r.vmUuid, r.name, r, mode, limit);
        }
    }

    private void stop(String vmUuid, String name, PbxRow row, Mode mode, int limit) {
        String what = "PSE " + name + " is still in its Yeastar setup wizard " + limit + " minutes after it started";
        if (mode != Mode.LIVE) {
            if (dryRunNoticeSent.add(vmUuid)) {
                alerts.raise("Voice: would stop " + name + " (voice.pbx.mode=dryrun)", what + ". It would be stopped now.");
                history.record(row == null ? "vm" : "pbx", row == null ? vmUuid : row.uuid, "VOICE.PBX.WATCHDOG.STOP", "Dry run: " + what + "; would stop the VM", null);
            }
            return;
        }
        try {
            vms.stop(vmUuid);
        } catch (RuntimeException e) {
            alerts.raise("Voice: could not stop " + name, what + ", and stopping it failed: " + e.getMessage() + ". It will be retried at the next check.");
            events.event("VOICE.PBX.WATCHDOG.STOP", what + "; stopping failed: " + e.getMessage(), false);
            return;
        }
        Instant now = clock.get();
        if (row != null) {
            repo.setSetupState(row.uuid, PbxRow.STOPPED);
            repo.setWatchdogStopped(row.uuid, now);
            repo.setRunningSince(row.uuid, null);
        }
        untrackedSince.remove(vmUuid);
        history.record(row == null ? "vm" : "pbx", row == null ? vmUuid : row.uuid, "VOICE.PBX.WATCHDOG.STOP", what + "; the VM was stopped through CloudStack", null);
        events.event("VOICE.PBX.WATCHDOG.STOP", what + "; the VM was stopped through CloudStack", true);
        alerts.raise("Voice: stopped " + name + " (setup wizard not completed)", what + ". The VM was stopped. Start it again and run setupVoicePbx to resume, "
                + "or register its API credentials with updateVoicePbx.");
    }

    /** Minutes until the VM would be stopped, or null when this PBX is not being watched (or the clock has not started). Shown on the PBXs page. */
    public static Integer minutesLeft(PbxRow r, int limit, Instant now) {
        if (limit <= 0 || r == null || !"yeastar_pse".equals(r.kind) || !r.inSetup() || PbxRow.STOPPED.equals(r.setupState) && r.runningSince == null) {
            return null;
        }
        if (r.runningSince == null) {
            return limit;
        }
        long left = Duration.between(now, r.runningSince.plus(Duration.ofMinutes(limit))).toMinutes();
        return (int) Math.max(0, left);
    }
}
