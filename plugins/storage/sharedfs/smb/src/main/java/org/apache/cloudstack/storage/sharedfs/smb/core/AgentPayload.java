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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Files to write into the guest, then one command to run; what a flavour asks core to do through the guest agent. */
public class AgentPayload {
    /** A file written by the hypervisor's guest agent. */
    public static final class FileWrite {
        public final String path;
        public final byte[] content;
        public final String mode;

        public FileWrite(String path, byte[] content, String mode) {
            this.path = path;
            this.content = content;
            this.mode = mode;
        }
    }

    public final List<FileWrite> writes = new ArrayList<>();
    public List<String> argv = new ArrayList<>();
    public int timeoutSeconds = 120;

    public AgentPayload write(String path, String text, String mode) {
        writes.add(new FileWrite(path, text.getBytes(StandardCharsets.UTF_8), mode));
        return this;
    }

    public AgentPayload command(int timeoutSeconds, String... argv) {
        this.argv = List.of(argv);
        this.timeoutSeconds = timeoutSeconds;
        return this;
    }
}
