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

    /**
     * The command line. Every argument after the program that is not printable ASCII (or already starts with {@value #B64}) is sent as
     * {@value #B64}base64(UTF-8): the Proxmox guest agent stalled twice in the lab right after an exec with a non-ASCII argument, and AD names,
     * OUs and folder names may be anything. The agent decodes the prefix in its option parser.
     */
    public AgentPayload command(int timeoutSeconds, String... argv) {
        List<String> out = new ArrayList<>(argv.length);
        for (int i = 0; i < argv.length; i++) {
            out.add(i == 0 ? argv[i] : asciiArg(argv[i]));
        }
        this.argv = List.copyOf(out);
        this.timeoutSeconds = timeoutSeconds;
        return this;
    }

    public static final String B64 = "b64:";

    public static String asciiArg(String v) {
        if (v == null) {
            return null;
        }
        boolean plain = !v.startsWith(B64);
        for (int i = 0; plain && i < v.length(); i++) {
            char c = v.charAt(i);
            plain = c >= 0x20 && c < 0x7f;
        }
        return plain ? v : B64 + java.util.Base64.getEncoder().encodeToString(v.getBytes(StandardCharsets.UTF_8));
    }
}
