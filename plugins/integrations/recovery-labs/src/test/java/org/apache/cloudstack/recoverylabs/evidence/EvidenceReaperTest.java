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
package org.apache.cloudstack.recoverylabs.evidence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;
import org.junit.Before;
import org.junit.Test;

public class EvidenceReaperTest {
    private FakeWorkerTransport transport;
    private WorkerRow worker;
    private EvidenceReaper reaper;
    private List<String> remaining = new ArrayList<>();

    @Before
    public void setUp() {
        MemEvidenceRepo repo = new MemEvidenceRepo();
        transport = new FakeWorkerTransport();
        WorkerRegistry registry = new WorkerRegistry(repo, transport, (t, u, e, d, x) -> { });
        transport.handlers.put("capabilities", r -> new HashMap<>(FakeWorkerTransport.tools(true)));
        transport.handlers.put("cleanup", r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("remaining", new ArrayList<>(remaining));
            return m;
        });
        worker = registry.add("w", "h", null, null, transport.presentedHostKey, FakeWorkerTransport.PYZ, 1L);
        registry.test(worker.uuid, false, 1L);
        reaper = new EvidenceReaper(registry);
    }

    private ResourceRow row(ResourceKind kind, String ref) {
        ResourceRow r = new ResourceRow();
        r.id = 9;
        r.kind = kind.db();
        r.extRef = ref;
        return r;
    }

    @Test
    public void handlesExactlyTheEvidenceKinds() {
        assertTrue(reaper.handles(ResourceKind.RBD_CLONE));
        assertTrue(reaper.handles(ResourceKind.WORKER_MOUNT));
        for (ResourceKind k : ResourceKind.values()) {
            if (k != ResourceKind.RBD_CLONE && k != ResourceKind.WORKER_MOUNT) {
                assertFalse(k.name() + " belongs to another lane", reaper.handles(k));
            }
        }
    }

    @Test
    public void aMountIsDeletedWhenTheWorkerReportsNothingRemaining() {
        assertTrue(reaper.delete(row(ResourceKind.WORKER_MOUNT, worker.id + "|rl-42-web01-ev")));
        Map<String, Object> req = transport.requests.get(transport.requests.size() - 1);
        assertEquals("cleanup", req.get("op"));
        assertEquals("rl-42-web01-ev", req.get("id"));
        assertFalse(req.containsKey("clone"));
    }

    @Test
    public void aCloneNamesPoolAndImageForTheWorker() {
        assertTrue(reaper.delete(row(ResourceKind.RBD_CLONE, worker.id + "|rl-42-web01-ev|rbd-lab")));
        assertEquals("rbd-lab/rl-42-web01-ev", transport.requests.get(transport.requests.size() - 1).get("clone"));
    }

    @Test
    public void notVerifiedGoneMeansNotDeleted() {
        remaining = Collections.singletonList("worker_mount:/run/rl-worker/mnt/x");
        assertFalse(reaper.delete(row(ResourceKind.WORKER_MOUNT, worker.id + "|rl-42-web01-ev")));
    }

    @Test
    public void anUnreachableOrUnknownWorkerIsNotDeleted() {
        transport.unreachable = true;
        assertFalse(reaper.delete(row(ResourceKind.WORKER_MOUNT, worker.id + "|x")));
        transport.unreachable = false;
        assertFalse(reaper.delete(row(ResourceKind.WORKER_MOUNT, "999|x")));
        assertFalse(reaper.delete(row(ResourceKind.WORKER_MOUNT, "garbage")));
    }
}
