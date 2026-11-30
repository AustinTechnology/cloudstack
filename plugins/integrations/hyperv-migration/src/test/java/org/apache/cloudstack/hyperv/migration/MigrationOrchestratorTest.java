// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class MigrationOrchestratorTest {
    private static final String JOB = "11111111-2222-3333-4444-555555555555";
    private static final Map<String, Object> BINDING = Map.of("source_id", "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", "hosts", List.of("hv01.example.test"));

    private static MigrationOrchestrator.Job job() {
        var j = new MigrationOrchestrator.Job();
        j.uuid = JOB; j.engine = "e1";
        j.plan = Map.of("disks", List.of(Map.of("sourceDiskId", "SCSI:0:0", "storageTier", "PREMIUM_HDD", "destinationStorage", "ceph-hdd", "volumeUuid", "v", "offeringUuid", "o")));
        return j;
    }

    @Test public void everyProviderWritingDecisionCarriesTheServerOwnedToken() {
        for (String name : MigrationOrchestrator.HOLD) {
            var args = MigrationOrchestrator.engineArgs(job(), name, 4L, name.equals("ip_restore") ? "{}" : null, BINDING);
            assertEquals("hvmig:" + JOB, args.get("hold_token"));
        }
        for (String name : List.of("accept_boot", "retry_checks", "restart_ran")) {
            assertFalse(MigrationOrchestrator.engineArgs(job(), name, 4L, null, BINDING).containsKey("hold_token"));
        }
    }

    @Test public void bindingTravelsOnlyWithCredentialDecisions() {
        assertTrue(MigrationOrchestrator.engineArgs(job(), "start_cutover", 1L, null, BINDING).containsKey("source_id"));
        assertFalse(MigrationOrchestrator.engineArgs(job(), "finalize_resume", 1L, null, BINDING).containsKey("source_id"));
        assertFalse(MigrationOrchestrator.engineArgs(job(), "cleanup_ack", 1L, null, BINDING).containsKey("source_id"));
    }

    @Test public void finalizePayloadComesFromThePlanNeverTheCaller() {
        var args = MigrationOrchestrator.engineArgs(job(), "finalize", 9L, null, BINDING);
        assertEquals(Map.of("disks", List.of(Map.of("disk_id", "SCSI:0:0", "destination_tier", "Premium HDD", "destination_storage", "ceph-hdd"))), args.get("payload"));
        assertThrows(IllegalArgumentException.class, () -> MigrationOrchestrator.payload(job(), "start_cutover", "{\"x\":1}"));
        assertNull(MigrationOrchestrator.payload(job(), "start_cutover", null));
    }

    @Test public void ipRestorePayloadIsBoundedToOneAdapterPair() {
        var guid = "99999999-8888-7777-6666-555555555555";
        assertEquals(Map.of("slot", "net0", "source_guid", guid), MigrationOrchestrator.payload(job(), "ip_restore", "{\"slot\":\"net0\",\"source_guid\":\"" + guid + "\"}"));
        assertThrows(IllegalArgumentException.class, () -> MigrationOrchestrator.payload(job(), "ip_restore", "{\"slot\":\"net0;rm\",\"source_guid\":\"" + guid + "\"}"));
        assertThrows(IllegalArgumentException.class, () -> MigrationOrchestrator.payload(job(), "ip_restore", "{\"slot\":\"net0\",\"source_guid\":\"" + guid + "\",\"extra\":1}"));
    }

    @Test public void onlyDocumentedNothingChangedCodesAreRefusals() {
        var refused = PinnedMigrationTransport.refusal("{\"version\":1,\"ok\":false,\"error\":{\"code\":\"stale_revision\",\"message\":\"x\"}}".getBytes(StandardCharsets.UTF_8));
        assertTrue(refused instanceof EngineRefusal);
        assertEquals("stale_revision", ((EngineRefusal) refused).code());
        for (String code : List.of("ambiguous_outcome", "internal_error", "provider_unavailable")) {
            assertFalse(PinnedMigrationTransport.refusal(("{\"version\":1,\"ok\":false,\"error\":{\"code\":\"" + code + "\"}}").getBytes(StandardCharsets.UTF_8)) instanceof EngineRefusal);
        }
        assertFalse(PinnedMigrationTransport.refusal("not json".getBytes(StandardCharsets.UTF_8)) instanceof EngineRefusal);
    }

    @Test public void withoutTheCoreServicesNothingIsReady() {
        assertFalse(new MigrationOrchestrator().ready());
    }
}
