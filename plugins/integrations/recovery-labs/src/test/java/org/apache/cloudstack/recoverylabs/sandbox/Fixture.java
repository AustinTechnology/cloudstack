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
package org.apache.cloudstack.recoverylabs.sandbox;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.ResourceLog;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;

/** One lab target on a {@link FakePve}, one lab and job, runs on demand, and a fake clock that the sleeper moves. */
public class Fixture {
    /** The clock moves only when something sleeps, so a 180 s boot wait costs no time. */
    public static class StepClock extends Clock {
        public long millis = 1_800_000_000_000L;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }

    /** A resource log that keeps the state of every row, to assert the write-ahead order. */
    public static class RecordingLog implements ResourceLog {
        public final List<String> events = new ArrayList<>();
        public final Map<Long, String> state = new HashMap<>();
        public final Map<Long, String> ref = new HashMap<>();
        private long seq;

        @Override
        public long intend(RunRef run, ResourceKind kind, String extRef) {
            long id = ++seq;
            state.put(id, "intended");
            ref.put(id, extRef);
            events.add("intend " + kind.db() + " " + extRef);
            return id;
        }

        @Override
        public void created(long id) {
            state.put(id, "created");
            events.add("created " + ref.get(id));
        }

        @Override
        public void deleted(long id) {
            state.put(id, "deleted");
            events.add("deleted " + ref.get(id));
        }

        @Override
        public void failed(long id, String why) {
            state.put(id, "failed");
            events.add("failed " + ref.get(id));
        }
    }

    public final FakePve pve = new FakePve();
    public final MemSandboxStore vlans = new MemSandboxStore();
    public final StepClock clock = new StepClock();
    public final PveVms.Sleeper sleeper = ms -> clock.millis += ms;
    public final RecordingLog log = new RecordingLog();
    public final RlStore rl = mock(RlStore.class);
    public final TargetRef target = new TargetRef();
    public final Lab lab = new Lab();
    public final Job job = new Job();
    public final TargetResolver targets;
    public final PveApiFactory factory = t -> pve;
    public final List<RunVm> runVms = new ArrayList<>();

    public Fixture() {
        target.id = 7;
        target.name = "p3-lab";
        target.config.put(TargetConfig.BRIDGE, "vmbr9");
        target.config.put(TargetConfig.POOL, "recoverylabs");
        target.config.put(TargetConfig.TAG, "recoverylabs");
        target.config.put(TargetConfig.VMID_MIN, "990000");
        target.config.put(TargetConfig.VMID_MAX, "990999");
        target.config.put(TargetConfig.VERIFIER_TEMPLATE, "9000");
        lab.id = 3;
        lab.name = "lab-a";
        lab.targetId = 7L;
        job.id = 5;
        job.name = "nightly";
        job.labId = 3;
        when(rl.findJob(5L)).thenReturn(job);
        when(rl.findLab(3L)).thenReturn(lab);
        when(rl.runVms(org.mockito.ArgumentMatchers.anyLong())).thenAnswer(i -> Collections.unmodifiableList(runVms));
        TargetCatalog catalog = mock(TargetCatalog.class);
        when(catalog.find(7L)).thenReturn(target);
        targets = new TargetResolver(rl, Collections.singletonList(catalog));
        pve.template("pve3", 9000, "virtio=BC:24:11:00:00:01,bridge=vmbr0,firewall=1");
        for (int v : new int[] {1100, 1101, 1102}) {
            vlans.addVlan(v, clock.instant());
        }
    }

    /** A run of the job; core would have inserted the row. */
    public RunRef run(long id) {
        Run r = new Run();
        r.id = id;
        r.uuid = "run-" + id;
        r.jobId = 5;
        when(rl.findRun(id)).thenReturn(r);
        return new RunRef(id, r.uuid, 5, 2, null, "manual", false);
    }

    public LabNetworkImpl network() {
        return new LabNetworkImpl(vlans, targets, factory, clock, sleeper);
    }

    public VerifierImpl verifier() {
        return new VerifierImpl(vlans, rl, targets, factory, log, clock, sleeper, () -> 180);
    }

    public VerifierReaper reaper() {
        return new VerifierReaper(targets, factory, clock, sleeper);
    }

    /** A restored lab VM, powered off, with the NICs of a customer VM. */
    public FakePve.Vm labVm(int vmid, String... nics) {
        FakePve.Vm v = pve.add("pve3", vmid, "rl-1-web01", "stopped");
        for (int i = 0; i < nics.length; i++) {
            v.config.put("net" + i, nics[i]);
        }
        return v;
    }

    public VlanLease lease(RunRef run) {
        return network().lease(run);
    }
}
