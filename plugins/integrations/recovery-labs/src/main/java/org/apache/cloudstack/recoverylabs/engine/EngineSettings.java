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

import org.apache.cloudstack.recoverylabs.core.RlConfig;

/** The engine's tunables. Production reads the ConfigKeys at each use; a test constructs one with short intervals. */
public class EngineSettings {
    public String mode = "dryrun";
    public int maxConcurrentRuns = 2;
    public int runMaxMinutes = 240;
    public int bootTimeoutMinutes = 15;
    public double ramFactor = 1.2;
    public String failoverReserve = "vcpu=70,ramgb=124,diskgb=8000";
    public String sweeperMode = "alert";
    public int sweeperGraceMinutes = 60;
    /** Pause between polls of a restore or of a boot group's checks. */
    public long pollMillis = 15000;
    public int leaseSeconds = 120;

    public static EngineSettings fromConfig() {
        EngineSettings s = new EngineSettings();
        s.mode = RlConfig.Mode.value();
        s.maxConcurrentRuns = RlConfig.MaxConcurrentRuns.value();
        s.runMaxMinutes = RlConfig.RunMaxMinutes.value();
        s.bootTimeoutMinutes = RlConfig.VmBootTimeoutMinutes.value();
        s.ramFactor = RlConfig.AdmissionRamFactor.value();
        s.failoverReserve = RlConfig.FailoverReserve.value();
        s.sweeperMode = RlConfig.SweeperMode.value();
        s.sweeperGraceMinutes = RlConfig.SweeperGraceMinutes.value();
        return s;
    }

    /** Re-read on every use so a changed ConfigKey applies without a restart. Overridden by tests. */
    public EngineSettings current() {
        EngineSettings c = fromConfig();
        c.pollMillis = pollMillis;
        c.leaseSeconds = leaseSeconds;
        return c;
    }
}
