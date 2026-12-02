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
package org.apache.cloudstack.recoverylabs.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.recoverylabs.core.JobSpecs;
import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.core.Redact;
import org.apache.cloudstack.recoverylabs.core.RlConfig;
import org.apache.cloudstack.recoverylabs.core.Versions;
import org.apache.cloudstack.recoverylabs.engine.StatusRules.VmOutcome;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Phase;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Result;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Status;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.VmState;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Artefact;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetCapacity;
import org.junit.Test;

/** The pure rules: Status, Result, admission, retention, job JSON, versions and redaction. */
public class RulesTest {

    @Test
    public void statusPrecedenceAndRollUp() {
        assertEquals(Status.IN_PROGRESS, StatusRules.status(Phase.RESTORING, null, false, false, false));
        assertEquals(Status.INPUT_REQUIRED, StatusRules.status(Phase.QUEUED, null, false, false, true));
        assertEquals(Status.COMPLETED, StatusRules.status(Phase.DONE, Result.VERIFIED, false, false, false));
        assertEquals("Not verified means the product worked", Status.COMPLETED, StatusRules.status(Phase.DONE, Result.NOT_VERIFIED, false, false, false));
        assertEquals("Cancelled rolls up to Completed", Status.COMPLETED, StatusRules.status(Phase.DONE, Result.CANCELLED, false, false, false));
        assertEquals(Status.FAILED, StatusRules.status(Phase.DONE, Result.ERROR, false, false, false));
        // incomplete teardown: Input Required while the VLAN is quarantined, Failed once an admin released it, whatever the result
        assertEquals(Status.INPUT_REQUIRED, StatusRules.status(Phase.DONE, Result.VERIFIED, true, false, false));
        assertEquals(Status.FAILED, StatusRules.status(Phase.DONE, Result.VERIFIED, true, true, false));
        assertEquals(Status.INPUT_REQUIRED, StatusRules.status(Phase.DONE, Result.ERROR, true, false, false));
    }

    @Test
    public void resultFollowsRequiredVmsAndWarnings() {
        VmOutcome ok = new VmOutcome(true, VmState.HEALTHY, false);
        VmOutcome warn = new VmOutcome(true, VmState.HEALTHY, true);
        VmOutcome badRequired = new VmOutcome(true, VmState.TIMED_OUT, false);
        VmOutcome badOptional = new VmOutcome(false, VmState.UNHEALTHY, false);
        assertEquals(Result.VERIFIED, StatusRules.result(Arrays.asList(ok, ok), false, false));
        assertEquals(Result.WARNINGS, StatusRules.result(Arrays.asList(ok, warn), false, false));
        assertEquals(Result.WARNINGS, StatusRules.result(Arrays.asList(ok, badOptional), false, false));
        assertEquals(Result.NOT_VERIFIED, StatusRules.result(Arrays.asList(ok, badRequired), false, false));
        assertEquals(Result.NOT_VERIFIED, StatusRules.result(Collections.singletonList(badOptional), false, false));
        assertEquals(Result.NOT_VERIFIED, StatusRules.result(Collections.emptyList(), false, false));
        assertEquals(Result.CANCELLED, StatusRules.result(Collections.singletonList(ok), true, false));
        assertEquals(Result.ERROR, StatusRules.result(Collections.singletonList(ok), true, true));
    }

    private static Admission.Limits limits() {
        Admission.Limits l = new Admission.Limits();
        l.maxConcurrentRuns = 2;
        l.labMaxVms = 10;
        l.labMaxVcpu = 16;
        l.labMaxRamGb = 64;
        l.labMaxDiskGb = 2000;
        l.reserve = Admission.Reserve.parse("vcpu=70,ramgb=124,diskgb=8000");
        return l;
    }

    private static Admission.Demand demand(int vms, int vcpu, long ramMb, long diskGb) {
        Admission.Demand d = new Admission.Demand();
        d.vms = vms;
        d.vcpu = vcpu;
        d.ramMb = ramMb;
        d.diskGb = diskGb;
        return d;
    }

    @Test
    public void failoverReserveDefaultsToZeroSoASmallLabIsAdmitted() {
        assertEquals("vcpu=0,ramgb=0,diskgb=0", RlConfig.FailoverReserve.defaultValue());
        assertEquals("vcpu=0,ramgb=0,diskgb=0", new EngineSettings().failoverReserve);
        Admission.Limits l = limits();
        l.reserve = Admission.Reserve.parse(RlConfig.FailoverReserve.defaultValue());
        assertEquals(0, l.reserve.vcpu);
        assertEquals(0L, l.reserve.ramGb);
        assertEquals(0L, l.reserve.diskGb);
        // 16 GB free: with the old 124 GB reserve nothing fits; with the default an 8 GB job (x 1.2) is admitted
        Admission.Snapshot small = new Admission.Snapshot();
        small.capacity = new TargetCapacity();
        small.capacity.freeRamMb = 16 * 1024;
        assertTrue(Admission.decide(l, demand(1, 2, 8 * 1024, 0), small).admit);
        assertFalse(Admission.decide(limits(), demand(1, 2, 8 * 1024, 0), small).admit);
    }

    @Test
    public void admissionHonoursCountsCapacityReserveAndLabCaps() {
        Admission.Snapshot idle = new Admission.Snapshot();
        assertTrue(Admission.decide(limits(), demand(2, 4, 8192, 100), idle).admit);

        Admission.Snapshot busy = new Admission.Snapshot();
        busy.running = 2;
        Admission.Decision d = Admission.decide(limits(), demand(2, 4, 8192, 100), busy);
        assertFalse(d.admit);
        assertFalse(d.reject);
        assertTrue(d.reason, d.reason.contains("2 of 2 runs"));

        // 140 GB free, 124 GB reserved for failover: 16 GB left, and 8 GB x 1.2 fits, 20 GB does not
        Admission.Snapshot tight = new Admission.Snapshot();
        tight.capacity = new TargetCapacity();
        tight.capacity.freeRamMb = 140 * 1024;
        assertTrue(Admission.decide(limits(), demand(2, 4, 8 * 1024, 0), tight).admit);
        Admission.Decision no = Admission.decide(limits(), demand(2, 4, 20 * 1024, 0), tight);
        assertFalse(no.admit);
        assertTrue(no.reason, no.reason.contains("failover reserve"));

        Admission.Decision over = Admission.decide(limits(), demand(11, 4, 8192, 0), idle);
        assertTrue("a job that can never fit the lab is rejected, not queued for ever", over.reject);

        Admission.Snapshot staging = new Admission.Snapshot();
        staging.capacity = new TargetCapacity();
        staging.capacity.stagingFreeGb = 10;
        assertFalse(Admission.decide(limits(), demand(1, 2, 4096, 500), staging).admit);

        assertEquals(70, Admission.Reserve.parse("vcpu=70,ramgb=124,diskgb=8000").vcpu);
        assertEquals(0, Admission.Reserve.parse("nonsense").ramGb);
    }

    @Test
    public void retentionNeverLetsAReportPinPassedArtefacts() {
        Instant ended = Instant.parse("2026-12-01T00:00:00Z");
        assertEquals(Instant.parse("2027-03-01T00:00:00Z"), RetentionPolicy.expiry(ended, Result.VERIFIED, 90, 400, null));
        assertEquals(ended.plusSeconds(400L * 86400), RetentionPolicy.expiry(ended, Result.NOT_VERIFIED, 90, 400, null));
        assertEquals(ended.plusSeconds(30L * 86400), RetentionPolicy.expiry(ended, Result.VERIFIED, 90, 400, 30));
        assertEquals("a job override never shortens failed-run evidence", ended.plusSeconds(400L * 86400),
                RetentionPolicy.expiry(ended, Result.ERROR, 90, 400, 30));
    }

    private static JobVm vm(String name) {
        JobVm v = new JobVm();
        v.name = name;
        v.backupObjectRef = "obj";
        return v;
    }

    @Test
    public void jobJsonIsValidatedAndDefaultsFollowTheAgent() {
        JobVm v = vm("dc");
        assertEquals("heartbeat", JobSpecs.checks(v).get(0).type);
        v.noAgent = true;
        assertEquals("a VM with no agent defaults to ping", "ping", JobSpecs.checks(v).get(0).type);
        v.checks = "[{\"type\":\"tcp\"}]";
        try {
            JobSpecs.validate(v);
            fail("tcp needs a port");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("params.port"));
        }
        v.checks = "[{\"type\":\"smtp\"}]";
        try {
            JobSpecs.validate(v);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Unknown check type"));
        }
        v.checks = "[{\"type\":\"tcp\",\"params\":{\"port\":\"445\"}}]";
        v.hwProfile = "{\"firmware\":\"uefi\",\"disk_bus\":\"nvme\"}";
        try {
            JobSpecs.validate(v);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("disk_bus"));
        }
        List<JobVm> vms = JobSpecs.parseVms("[{\"name\":\"a\",\"backupobjectref\":\"x\",\"bootgroup\":2,\"checks\":[{\"type\":\"ping\"}]}]");
        assertEquals(2, vms.get(0).bootGroup);
        try {
            JobSpecs.parseVms("[{\"name\":\"a\",\"backupobjectref\":\"x\"},{\"name\":\"A\",\"backupobjectref\":\"y\"}]");
            fail("duplicate names");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Two VMs"));
        }
        try {
            JobSpecs.parseVms("not json");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("valid JSON"));
        }
    }

    @Test
    public void fileExpectationsAreChecked() {
        FileSpec f = new FileSpec();
        f.path = "C:/a";
        f.minSize = 5L;
        f.regex = "rest.red";
        Artefact a = new Artefact();
        a.data = "hello restored".getBytes();
        a.meta.put("size", "14");
        assertNull(FileExpect.check(f, a));
        f.sha256 = "00";
        assertTrue(FileExpect.check(f, a).contains("different sha256"));
        f.sha256 = null;
        f.regex = "nope";
        assertTrue(FileExpect.check(f, a).contains("does not match"));
    }

    @Test
    public void versionsAndRedaction() {
        assertTrue(Versions.atLeast("13.1.2.57", 13, 1));
        assertTrue(Versions.atLeast("14.0", 13, 1));
        assertFalse(Versions.atLeast("12.3.2.1", 13, 1));
        assertFalse(Versions.atLeast("garbage", 13, 1));
        assertEquals("01208ee8", Versions.pluginIdOf("/extension/01208ee8/api/v1"));
        assertEquals("{\"password\":\"***\"}", Redact.text("{\"password\":\"hunter2\"}"));
        assertEquals("login?password=***", Redact.text("login?password=hunter2"));
        assertNull(Redact.text(null));
    }
}
