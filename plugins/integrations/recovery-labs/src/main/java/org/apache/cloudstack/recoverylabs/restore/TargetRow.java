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

import java.time.Instant;

/** One row of {@code rl_target} (DESIGN 3.2). The token secret is kept encrypted here; it is decrypted only when a {@code TargetRef} is built. */
public class TargetRow {
    public long id;
    public String uuid;
    public String name;
    public String kind = "proxmox";
    public Long clusterId;
    public String pveApi;
    public String tokenId;
    public String tokenSecretEnc;
    public boolean validateSsl;
    public String pool = "recoverylabs";
    public int vmidMin = 990000;
    public int vmidMax = 990999;
    public String tag = "recoverylabs";
    public String bridge = "vmbr0";
    public String stagingStorage = "veeam-restore";
    public String restoreStorage;
    public String verifierTemplate;
    public Long workerId;
    public int maxConcurrentRuns = 2;
    public String readiness = "Unknown";
    public String readinessDetail;
    public Instant lastTested;
    public Instant created;
}
