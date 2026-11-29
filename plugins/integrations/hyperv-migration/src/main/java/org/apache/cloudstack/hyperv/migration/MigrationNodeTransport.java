// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import java.io.IOException;
import java.util.Map;

/** One versioned bounded JSON request per SSH call. No arbitrary command or caller path. */
public interface MigrationNodeTransport {
    final class NodeTarget {
        private final String hostname;
        private final int port;
        private final String sshUser;
        private final String credentialReference;
        private final String pinnedHostKey;
        private final String engineSha256;
        private final String fixedCommand;

        public NodeTarget(String hostname, int port, String sshUser, String credentialReference, String pinnedHostKey, String engineSha256, String fixedCommand) {
            this.hostname = hostname;
            this.port = port;
            this.sshUser = sshUser;
            this.credentialReference = credentialReference;
            this.pinnedHostKey = pinnedHostKey;
            this.engineSha256 = engineSha256;
            this.fixedCommand = fixedCommand;
        }

        public String hostname() { return hostname; }

        public int port() { return port; }

        public String sshUser() { return sshUser; }

        public String credentialReference() { return credentialReference; }

        public String pinnedHostKey() { return pinnedHostKey; }

        public String engineSha256() { return engineSha256; }

        public String fixedCommand() { return fixedCommand; }
    }
    Map<String, Object> request(NodeTarget target, Map<String, Object> request,
                                MigrationCredentialVault vault) throws IOException;
}
