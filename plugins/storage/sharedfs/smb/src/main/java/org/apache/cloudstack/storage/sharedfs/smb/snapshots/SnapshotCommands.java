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
 * The guest commands of the snapshot operations. A flavour bean may implement this interface to bring its own (the Windows flavour would drive
 * VSS); a flavour that does not gets {@link AgentCliSnapshotCommands}, the documented command line of the Samba agent. Payloads contain no secret.
 */
public interface SnapshotCommands {
    /**
     * Takes a read-only snapshot of every share, all with the GMT token {@code token}. The command prints a JSON object with the key {@code shares}
     * (an array of the share names it snapshotted, empty when the server has no shares) and exits 0.
     */
    AgentPayload create(String token);

    /** Deletes the snapshot with that token of every share. Idempotent: an absent snapshot is a success. */
    AgentPayload delete(String token);

    /**
     * Copies a share, or {@code relativePath} inside it (null: the whole share), from the snapshot into the new folder {@code destFolder} at the top of
     * the share, preserving ACLs. It refuses to overwrite an existing folder, fails when the snapshot of that share does not exist, and never changes
     * anything outside {@code destFolder}.
     */
    AgentPayload restore(String shareName, String token, String relativePath, String destFolder, int timeoutSeconds);
}
