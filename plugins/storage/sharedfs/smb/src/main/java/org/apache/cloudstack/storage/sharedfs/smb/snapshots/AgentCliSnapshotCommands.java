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

import org.apache.cloudstack.storage.sharedfs.smb.core.AgentPayload;

/**
 * The command line of the in-guest agent for snapshots (contract with the samba lane). The agent is {@value #AGENT}; arguments are passed as an
 * argument vector, never through a shell.
 * <pre>
 * fileshare-agent snapshot create  --token T                  prints {"token":T,"shares":["a","b"]}
 * fileshare-agent snapshot delete  --token T                  prints {"token":T,"deleted":["a","b"]}
 * fileshare-agent snapshot restore --share S --token T --dest Restored-YYYYMMDD-HHMMSS [--path rel/dir]
 *                                                             prints {"folder":"Restored-...","files":N,"bytes":N}
 * </pre>
 * The agent never takes or deletes snapshots on its own: the management server decides when (schedule, prune). The snapshots live in
 * {@code /srv/shares/.snapshots/<share>/<token>} and Samba exposes them through shadow_copy2, see {@link SnapshotsDesiredStateContributor}.
 */
public class AgentCliSnapshotCommands implements SnapshotCommands {
    public static final String AGENT = "/usr/local/sbin/fileshare-agent";
    private static final int SNAPSHOT_TIMEOUT = 300;

    @Override
    public AgentPayload create(String token) {
        return new AgentPayload().command(SNAPSHOT_TIMEOUT, AGENT, "snapshot", "create", "--token", token);
    }

    @Override
    public AgentPayload delete(String token) {
        return new AgentPayload().command(SNAPSHOT_TIMEOUT, AGENT, "snapshot", "delete", "--token", token);
    }

    @Override
    public AgentPayload restore(String shareName, String token, String relativePath, String destFolder, int timeoutSeconds) {
        if (relativePath == null) {
            return new AgentPayload().command(timeoutSeconds, AGENT, "snapshot", "restore", "--share", shareName, "--token", token, "--dest", destFolder);
        }
        return new AgentPayload().command(timeoutSeconds, AGENT, "snapshot", "restore", "--share", shareName, "--token", token, "--dest", destFolder, "--path", relativePath);
    }
}
