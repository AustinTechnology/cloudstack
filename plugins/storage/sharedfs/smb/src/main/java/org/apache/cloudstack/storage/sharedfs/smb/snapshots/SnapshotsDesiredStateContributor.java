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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredState;
import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredStateContributor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;

/**
 * The {@code snapshots} section of the desired state. Contract with the agent (DESIGN 8.1 as built):
 * <ul>
 * <li>{@code snapdir} and {@code format}: where the read-only snapshots live (each share's under {@code <snapdir>/<share>/<token>}) and how a token is
 * formatted, for Samba's shadow_copy2 ({@code shadow:snapdir}, {@code shadow:format}, {@code shadow:localtime = no}). The agent configures Previous
 * Versions from these on every share.</li>
 * <li>{@code managedBy = "server"}: the agent never takes, prunes or deletes a snapshot by itself. The management server schedules (it needs the policy
 * and the History) and calls {@code snapshot create|delete|restore}. A snapshot that is in the guest but unknown to the server is left alone: deletion
 * is never inferred from absence.</li>
 * <li>{@code policy}: what the server applies, for the agent's status and logs only.</li>
 * </ul>
 */
public class SnapshotsDesiredStateContributor implements DesiredStateContributor {
    public static final String SECTION = "snapshots";
    public static final int VERSION = 1;
    public static final String SNAPDIR = "/srv/shares/.snapshots";
    public static final String FORMAT = "@GMT-%Y.%m.%d-%H.%M.%S";

    @Inject
    private SnapshotStore store;

    @Override
    public void contribute(FileServer server, DesiredState state) {
        SnapshotPolicy p = store.policy(server.id);
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("schedule", p.schedule);
        policy.put("hours", p.hours);
        policy.put("days", p.daysCsv());
        policy.put("timezone", p.timezone);
        policy.put("keepHourly", p.keepHourly);
        policy.put("keepDaily", p.keepDaily);
        policy.put("keepWeekly", p.keepWeekly);
        Map<String, Object> section = new LinkedHashMap<>();
        section.put("version", VERSION);
        section.put("snapdir", SNAPDIR);
        section.put("format", FORMAT);
        section.put("managedBy", "server");
        section.put("policy", policy);
        state.section(SECTION, section);
    }
}
