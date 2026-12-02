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

import java.util.List;

import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.EvidenceRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.StoreRow;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;

/**
 * Persistence of the evidence lane's tables. {@link JdbcEvidenceRepo} is the production implementation (plain JDBC, as core does); the store, the
 * collector and the manager depend only on this interface so they are tested against an in-memory copy.
 */
public interface EvidenceRepo {
    List<WorkerRow> listWorkers();

    WorkerRow findWorker(long id);

    WorkerRow findWorkerByUuid(String uuid);

    long insertWorker(WorkerRow w);

    void saveWorker(WorkerRow w);

    void deleteWorker(long id);

    long insertEvidence(EvidenceRow e);

    EvidenceRow findEvidenceByUuid(String uuid);

    /** Rows of one run (and, when {@code vmName} is not null, of one VM), oldest first. */
    List<EvidenceRow> listEvidenceOfRun(String runUuid, String vmName);

    /** Rows whose object still exists and whose run is {@code runId}. */
    List<EvidenceRow> liveEvidenceOfRun(long runId);

    /** Ids of the runs that still have an object in the bucket. */
    List<Long> runsWithLiveEvidence();

    /** The object is gone; the row, its hash and its key stay as the record. */
    void markPurged(long id);

    /** The saved store settings, or null. */
    StoreRow loadStore();

    void saveStore(StoreRow s);
}
