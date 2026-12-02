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
package org.apache.cloudstack.storage.sharedfs.smb.samba;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.smb.core.AgentPayload;
import org.apache.cloudstack.storage.sharedfs.smb.core.AgentStatus;
import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredState;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.JoinRequest;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The {@code samba} file server flavour (DESIGN 2.2, 3.4): Samba on a btrfs data disk in a Debian 13 gateway VM. It renders and parses only;
 * core talks to the guest. The in-guest agent {@code fsagent.py} is shipped from this plugin (a classpath resource) on every bootstrap and
 * converge, so the template is plain Debian + Samba and the agent version always matches the plugin. Contract with the other lanes: see
 * {@link SambaAgent}.
 */
public class SambaFlavor implements FileServerFlavor {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String RESOURCE = "/org/apache/cloudstack/storage/sharedfs/smb/samba/fsagent.py";
    private static final Pattern VERSION = Pattern.compile("(?m)^AGENT_VERSION = \"([^\"]+)\"");
    /** The guest-agent file write is capped (pve-ext): 46080 bytes. */
    static final int MAX_FILE_BYTES = 46080;

    private volatile String agentText;

    @Override
    public String name() {
        return "samba";
    }

    @Override
    public SharedFS.FileSystemType fsType() {
        return SharedFS.FileSystemType.BTRFS;
    }

    /** S1: 10 sessions use about 60 MB on top of a 280 MB idle system. The offering decides what customers get (DESIGN 4.3: 2 vCPU / 2 GB). */
    @Override
    public int minCpu() {
        return 1;
    }

    @Override
    public long minRamMb() {
        return 1024;
    }

    @Override
    public AgentPayload bootstrap(FileServer server) {
        return agentPayload().command(900, SambaAgent.AGENT, "bootstrap");
    }

    @Override
    public AgentPayload render(DesiredState state) {
        return agentPayload().write(SambaAgent.DESIRED, state.toJson(), "0600").command(600, SambaAgent.AGENT, "apply", SambaAgent.DESIRED);
    }

    @Override
    public AgentPayload join(FileServer server, JoinRequest request) {
        AgentPayload p = new AgentPayload();
        java.util.List<String> argv = new java.util.ArrayList<>(java.util.List.of(SambaAgent.AGENT, "join", "--realm", request.realm, "--user", request.username,
                "--secret-file", SambaAgent.JOIN_SECRET));
        if (request.ou != null && !request.ou.isBlank()) {
            argv.add("--ou");
            argv.add(request.ou);
        }
        if (request.adminGroup != null && !request.adminGroup.isBlank()) {
            argv.add("--admin-group");
            argv.add(request.adminGroup);
        }
        return p.command(600, argv.toArray(new String[0]));
    }

    @Override
    public AgentPayload status(FileServer server) {
        return new AgentPayload().command(120, SambaAgent.AGENT, "status");
    }

    @Override
    public AgentStatus parseStatus(String json) {
        AgentStatus s = new AgentStatus();
        s.raw = json;
        try {
            JsonNode n = MAPPER.readTree(json);
            s.health = n.path("health").asText("unknown");
            s.agentVersion = n.path("agent").path("version").asText(null);
            JsonNode storage = n.path("storage");
            s.capacityBytes = storage.hasNonNull("capacityBytes") ? storage.get("capacityBytes").asLong() : null;
            s.usedBytes = storage.hasNonNull("usedBytes") ? storage.get("usedBytes").asLong() : null;
            s.directoryState = n.path("directory").path("state").asText(null);
            return s;
        } catch (IOException | RuntimeException e) {
            throw new CloudRuntimeException("The file server agent answered something that is not a status document");
        }
    }

    /** The agent write that goes with every bootstrap and apply: idempotent, and it keeps the guest's agent at the plugin's version. */
    private AgentPayload agentPayload() {
        return new AgentPayload().write(SambaAgent.AGENT, agentScript(), "0755");
    }

    /** The agent script, read once from the classpath. */
    String agentScript() {
        String t = agentText;
        if (t == null) {
            try (InputStream in = SambaFlavor.class.getResourceAsStream(RESOURCE)) {
                if (in == null) {
                    throw new CloudRuntimeException("The file server agent script is missing from the plugin");
                }
                t = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new CloudRuntimeException("Cannot read the file server agent script", e);
            }
            if (t.getBytes(StandardCharsets.UTF_8).length > MAX_FILE_BYTES) {
                throw new CloudRuntimeException("The file server agent script is larger than the guest agent can write");
            }
            agentText = t;
        }
        return t;
    }

    /** The version of the shipped agent. */
    public String agentVersion() {
        Matcher m = VERSION.matcher(agentScript());
        return m.find() ? m.group(1) : null;
    }
}
