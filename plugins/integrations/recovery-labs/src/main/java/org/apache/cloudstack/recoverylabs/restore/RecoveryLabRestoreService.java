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
package org.apache.cloudstack.recoverylabs.restore;

import java.util.List;

import org.apache.cloudstack.recoverylabs.restore.api.response.RecoveryLabRestorePointResponse;
import org.apache.cloudstack.recoverylabs.restore.api.response.RecoveryLabTargetResponse;

/** The restore lane's API (DESIGN 12.1 commands 23-28). Every method is for a Root Admin. Null parameters mean "not given". */
public interface RecoveryLabRestoreService {

    /** Fields of a target; used for add (the required ones set) and update (only the fields given). */
    class TargetParams {
        public String name;
        public String kind;
        public String clusterId;
        public String pveApi;
        public String tokenId;
        public String tokenSecret;
        public Boolean validateSsl;
        public String pool;
        public Integer vmidMin;
        public Integer vmidMax;
        public String tag;
        public String bridge;
        public String stagingStorage;
        public String restoreStorage;
        public String verifierTemplate;
        /** Worker UUID; blank clears; null leaves it. */
        public String workerId;
        public Integer maxConcurrentRuns;
    }

    List<RecoveryLabTargetResponse> listTargets(String id);

    RecoveryLabTargetResponse addTarget(TargetParams p);

    RecoveryLabTargetResponse updateTarget(String id, TargetParams p);

    void deleteTarget(String id);

    RecoveryLabTargetResponse testTarget(String id);

    List<RecoveryLabRestorePointResponse> listRestorePoints(String sourceId, String backupObjectId);
}
