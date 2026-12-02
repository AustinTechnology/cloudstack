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

import java.util.List;

/**
 * The control channel to the gateway (DESIGN 7.2, P5): the hypervisor's guest agent, reached through the Proxmox extension. There is no IP path
 * between the management server and the gateway. The implementation belongs to the pve-ext lane; core only defines what it needs and fails
 * closed when no bean provides it.
 *
 * <p>Implementations must treat {@code stdin} and file contents as secret: never log them, never put them in an error message.</p>
 */
public interface GuestAgentChannel {
    /** Thrown for any failure of the channel. The message is safe to show and to store. */
    class GuestAgentException extends Exception {
        public GuestAgentException(String message) {
            super(message);
        }

        public GuestAgentException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** The command did not finish within its timeout. */
    class GuestAgentTimeoutException extends GuestAgentException {
        public GuestAgentTimeoutException(String message) {
            super(message);
        }
    }

    /** The outcome of a command in the guest. Output is capped by the implementation. */
    final class ExecResult {
        public final int exitCode;
        public final String stdout;
        public final String stderr;

        public ExecResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    /** True when the guest agent of the VM answers. */
    boolean ping(long vmId);

    void writeFile(long vmId, String path, byte[] content, String mode) throws GuestAgentException;

    ExecResult exec(long vmId, List<String> argv, String stdin, int timeoutSeconds) throws GuestAgentException;
}
