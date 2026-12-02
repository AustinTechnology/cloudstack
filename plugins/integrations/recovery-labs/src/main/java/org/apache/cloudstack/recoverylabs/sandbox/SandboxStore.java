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

import java.time.Instant;
import java.util.List;

/** Persistence of the sandbox lane's two tables ({@code rl_vlan}, {@code rl_script}). {@link JdbcSandboxStore} is production; tests use a memory copy. */
public interface SandboxStore {
    String FREE = "free";
    String LEASED = "leased";
    String QUARANTINED = "quarantined";

    class VlanRow {
        public long id;
        public String uuid;
        public int vlan;
        public String state;
        public Long runId;
        public String runUuid;
        public String jobName;
        public Long domainId;
        public Instant leased;
        public Instant quarantined;
        public String reason;
        public Instant created;
    }

    class ScriptRow {
        public long id;
        public String uuid;
        public String name;
        public int version;
        public String description;
        public String interpreter = "sh";
        public int timeoutSec = 300;
        public String body;
        public String createdBy;
        public Instant created;
        public Instant removed;
    }

    // ---------------------------------------------------------------- pool

    /** All rows, each with the run, job name and domain that hold it; filtered by state and uuid when given. */
    List<VlanRow> listVlans(String state, String uuid);

    VlanRow findVlan(int vlan);

    void addVlan(int vlan, Instant now);

    /** Deletes a VLAN only while it is free. @return false when it was not free (or not there) */
    boolean removeFreeVlan(int vlan);

    /** Takes the lowest free VLAN for the run, or returns the one the run already holds. Null when none is free. */
    VlanRow lease(long runId, Instant now);

    /**
     * Frees a VLAN that is still leased to a run that is DONE: the run ended in the instant between {@code lease} and core's resource row, so core's
     * teardown never knew to release it. A quarantined VLAN is never touched. @return how many VLANs were freed
     */
    int freeStaleLeases();

    /** True while the VLAN is leased to the run. */
    boolean holdsLease(long runId, int vlan);

    /** Frees the run's VLAN (leased or quarantined). {@code vlan} 0 means whichever the run holds. Releasing nothing is not an error. */
    void release(long runId, int vlan);

    /** Keeps the run's VLAN out of the pool. Falls back to a free VLAN of that id when the run holds none. */
    void quarantine(long runId, int vlan, String reason, Instant now);

    // ---------------------------------------------------------------- scripts

    /** Latest live version of each script, or every live version. Filtered by name or uuid when given. */
    List<ScriptRow> listScripts(boolean allVersions, String name, String uuid);

    /** The live version, or the latest live version when {@code version} is null. */
    ScriptRow findScript(String name, Integer version);

    ScriptRow findScriptByUuid(String uuid);

    /** Highest version ever written for the name, deleted or not; 0 when the name is new. */
    int maxVersion(String name);

    void insertScript(ScriptRow row);

    /** Marks every version of the name deleted. Runs that recorded a version keep their evidence; the script can no longer be used. */
    void removeScript(String name, Instant now);
}
