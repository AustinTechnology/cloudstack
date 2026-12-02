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

import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceDownloadResponse;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceResponse;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceStoreResponse;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabWorkerResponse;

/** The evidence lane's API (DESIGN 12.1 commands 36-44). Every method checks the caller's rights itself. Null parameters mean "not given". */
public interface EvidenceService {
    List<RecoveryLabWorkerResponse> listWorkers(String id);

    RecoveryLabWorkerResponse addWorker(String name, String host, Integer port, String sshUser, String hostKey, String pyzSha256);

    RecoveryLabWorkerResponse updateWorker(String id, String name, String host, Integer port, String sshUser, String hostKey, String pyzSha256, boolean rotateKey);

    void deleteWorker(String id);

    RecoveryLabWorkerResponse testWorker(String id, boolean pin);

    /** Evidence of one run (by run id), or one item (by id), optionally of one VM. Scoped to the caller's domain. */
    List<RecoveryLabEvidenceResponse> listEvidence(String runId, String id, String vmName);

    RecoveryLabEvidenceDownloadResponse downloadEvidence(String id);

    RecoveryLabEvidenceStoreResponse updateStore(String endpoint, String publicEndpoint, String region, Boolean validateSsl, String accessKey, String secretKey);

    RecoveryLabEvidenceStoreResponse testStore(boolean settingsOnly);
}
