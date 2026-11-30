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
package org.apache.cloudstack.voice.pbx;

import java.time.Instant;

/** A {@code voice_pbx} row as the PBX lane needs it. Secrets never appear here: the admin password and API secret stay in the repository. */
public class PbxRow {
    public static final String PENDING = "pending";
    public static final String RUNNING = "running";
    public static final String COMPLETED = "completed";
    public static final String FAILED = "failed";
    public static final String STOPPED = "stopped_by_watchdog";
    public static final String NONE = "none";

    public long id;
    public String uuid;
    public String kind;
    public String name;
    public String vmUuid;
    public String baseUrl;
    public String tlsSha256;
    public boolean hasApiCredentials;
    public boolean hasAdminPassword;
    public String adminUsername;
    public Long trunkId;
    public String version;
    public String capacityJson;
    public String health;
    public String setupState;
    public Instant setupStarted;
    public Instant runningSince;
    public Instant watchdogStopped;
    public Instant lastSync;

    /** True while the PBX may still be in the Yeastar setup wizard: the watchdog's CloudStack-state signal (DESIGN 7.2). */
    public boolean inSetup() {
        return PENDING.equals(setupState) || RUNNING.equals(setupState) || FAILED.equals(setupState) || STOPPED.equals(setupState);
    }
}
