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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import org.apache.cloudstack.storage.sharedfs.SharedFS;

/**
 * The only part of a file server that differs between backends (DESIGN 3.4). A lane provides one bean per flavour ({@code samba},
 * {@code windows}); core finds them by type and refuses to create a server of a flavour that has no bean or no template.
 *
 * <p>The in-guest agent is idempotent: it receives the full desired state, converges and answers with a status JSON. The flavour renders
 * and parses; it never talks to the guest itself, core does that through {@link GuestAgentChannel}.</p>
 */
public interface FileServerFlavor {
    /** {@code samba} or {@code windows}; the value of {@code createFileServer flavor=}. */
    String name();

    /** The file system the data disk is formatted with: BTRFS or NTFS. */
    SharedFS.FileSystemType fsType();

    int minCpu();

    long minRamMb();

    /** First-boot work: the agent itself and the command that installs it. Contains no secret. */
    AgentPayload bootstrap(FileServer server);

    /** The command that makes the guest converge on the full desired state. Contains no secret. */
    AgentPayload render(DesiredState state);

    /** The command that joins the directory. The password is never in the payload: it is written to a tmpfs file by core (DESIGN 6.2). */
    AgentPayload join(FileServer server, JoinRequest request);

    /** The command that prints the status JSON (health, capacity, directory); read-only. */
    AgentPayload status(FileServer server);

    /** Parses the status JSON the agent printed. */
    AgentStatus parseStatus(String json);
}
