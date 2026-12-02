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
package org.apache.cloudstack.recoverylabs.core;

import java.util.List;

import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabBackupObjectResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabCapacityResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabHistoryResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabJobResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabOrphanResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabRunResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabRunVmResponse;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabSourceResponse;

/** The core API (DESIGN 12.1 commands 1-22). Every method checks the caller's rights itself. Null parameters mean "not given". */
public interface RecoveryLabService {

    /** Fields of a source; used for add (all required ones set) and update (only the fields given). */
    class SourceParams {
        public String name;
        public String kind;
        public String url;
        public String username;
        public String password;
        public String pveExtensionId;
        public Boolean vspc;
        public Integer maxConcurrentRestores;
        public String ccSite;
        public String copyMethod;
    }

    class LabParams {
        public String name;
        public String targetId;
        public String networkTemplate;
        public Integer maxVms;
        public Integer maxVcpu;
        public Integer maxRamGb;
        public Integer maxDiskGb;
        public Integer maxConcurrentRuns;
        public String nodeAffinity;
        public String verifier;
    }

    class JobParams {
        public String name;
        public Long domainId;
        public String sourceId;
        public String labId;
        public Long haloClientId;
        public String restorePointPolicy;
        public Integer maxRpAgeHours;
        public String failurePolicy;
        public String haloNotes;
        public Integer retentionDays;
        public String state;
        public String vms;
    }

    List<RecoveryLabSourceResponse> listSources(String id);

    RecoveryLabSourceResponse addSource(SourceParams p);

    RecoveryLabSourceResponse updateSource(String id, SourceParams p);

    void deleteSource(String id);

    RecoveryLabSourceResponse testSource(String id);

    List<RecoveryLabBackupObjectResponse> listBackupObjects(String sourceId, String keyword);

    List<RecoveryLabResponse> listLabs(String id);

    RecoveryLabResponse createLab(LabParams p);

    RecoveryLabResponse updateLab(String id, LabParams p);

    void deleteLab(String id);

    List<RecoveryLabJobResponse> listJobs(String id, Long domainId);

    RecoveryLabJobResponse createJob(JobParams p);

    RecoveryLabJobResponse updateJob(String id, JobParams p);

    void deleteJob(String id);

    List<RecoveryLabRunResponse> listRuns(String id, String jobId, Long domainId);

    RecoveryLabRunResponse startRun(String jobId, Boolean dryRun, String restorePointPolicy);

    RecoveryLabRunResponse cancelRun(String id);

    List<RecoveryLabRunVmResponse> listRunVms(String runId);

    List<RecoveryLabHistoryResponse> listHistory(String resourceType, String resourceId);

    List<RecoveryLabCapacityResponse> listCapacity();

    List<RecoveryLabOrphanResponse> listOrphans();

    boolean purgeOrphan(String id);
}
