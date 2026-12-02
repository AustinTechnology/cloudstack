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

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.EvidenceRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.StoreRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;

/** In-memory {@link EvidenceRepo}: what the store, collector and manager are tested against. */
public class MemEvidenceRepo implements EvidenceRepo {
    final Map<Long, WorkerRow> workers = new LinkedHashMap<>();
    final Map<Long, EvidenceRow> evidence = new LinkedHashMap<>();
    StoreRow store;
    private long seq = 0;

    @Override
    public List<WorkerRow> listWorkers() {
        return new ArrayList<>(workers.values());
    }

    @Override
    public WorkerRow findWorker(long id) {
        return workers.get(id);
    }

    @Override
    public WorkerRow findWorkerByUuid(String uuid) {
        return workers.values().stream().filter(w -> w.uuid.equals(uuid)).findFirst().orElse(null);
    }

    @Override
    public long insertWorker(WorkerRow w) {
        w.id = ++seq;
        w.uuid = UUID.randomUUID().toString();
        w.created = Instant.now();
        workers.put(w.id, w);
        return w.id;
    }

    @Override
    public void saveWorker(WorkerRow w) {
        workers.put(w.id, w);
    }

    @Override
    public void deleteWorker(long id) {
        workers.remove(id);
    }

    @Override
    public long insertEvidence(EvidenceRow e) {
        e.id = ++seq;
        e.uuid = UUID.randomUUID().toString();
        e.created = Instant.now();
        evidence.put(e.id, e);
        return e.id;
    }

    @Override
    public EvidenceRow findEvidenceByUuid(String uuid) {
        return evidence.values().stream().filter(e -> e.uuid.equals(uuid)).findFirst().orElse(null);
    }

    @Override
    public List<EvidenceRow> listEvidenceOfRun(String runUuid, String vmName) {
        List<EvidenceRow> out = new ArrayList<>();
        for (EvidenceRow e : evidence.values()) {
            if (runUuid.equals(e.runUuid) && (vmName == null || vmName.equals(e.vmName))) {
                out.add(e);
            }
        }
        return out;
    }

    @Override
    public List<EvidenceRow> liveEvidenceOfRun(long runId) {
        List<EvidenceRow> out = new ArrayList<>();
        for (EvidenceRow e : evidence.values()) {
            if (e.runId != null && e.runId == runId && e.purged == null) {
                out.add(e);
            }
        }
        return out;
    }

    @Override
    public List<Long> runsWithLiveEvidence() {
        List<Long> out = new ArrayList<>();
        for (EvidenceRow e : evidence.values()) {
            if (e.purged == null && e.runId != null && !out.contains(e.runId)) {
                out.add(e.runId);
            }
        }
        return out;
    }

    @Override
    public void markPurged(long id) {
        evidence.get(id).purged = Instant.now();
    }

    @Override
    public StoreRow loadStore() {
        return store;
    }

    @Override
    public void saveStore(StoreRow s) {
        s.updated = Instant.now();
        store = s;
    }
}
