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
package org.apache.cloudstack.storage.sharedfs.smb.identity;

import java.util.List;
import java.util.Map;

import org.apache.cloudstack.storage.sharedfs.smb.core.AgentPayload;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The two directory actions that core's flavour SPI has no method for, as calls to the guest agent (the join itself is
 * {@code FileServerFlavor.join}). Contract for the samba lane's agent, {@value #AGENT}:
 *
 * <ul>
 * <li>{@code preflight <request.json>}: request {@code {"realm","dcs":[...],"joined":bool}}; prints {@code {"checks":[...]}} as described in
 * {@link PreflightResult}; exit 0 even when a check fails (non-zero means the agent itself failed). When {@code joined} it adds
 * {@code join.secure_channel} ({@code net ads testjoin}).</li>
 * <li>{@code leave <request.json>}: request {@code {"realm","username"}} ({@code username} null: leave locally only). With a username the
 * password is the file {@value #LEAVE_SECRET}, which core deletes. Removes the computer object when it can, then the keytab and the
 * domain settings; prints {@code {"computerObjectRemoved":bool,"warning":"..."}}.</li>
 * </ul>
 *
 * Neither file carries a secret except the {@code .secret} one.
 */
public class DirectoryAgentCommands {
    public static final String AGENT = "/usr/local/sbin/fsagent";
    public static final String DIR = "/run/fsagent";
    public static final String JOIN_SECRET = DIR + "/join.secret";
    public static final String LEAVE_SECRET = DIR + "/leave.secret";
    public static final List<Integer> PORTS = List.of(53, 88, 389, 445, 464, 3268);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public AgentPayload preflight(String realm, List<String> controllers, boolean joined) {
        String path = DIR + "/preflight.json";
        return new AgentPayload().write(path, json(Map.of("realm", realm, "dcs", controllers, "joined", joined, "ports", PORTS)), "0600")
                .command(90, AGENT, "preflight", path);
    }

    /** {@code username} null leaves locally only; the caller then writes no secret file. */
    public AgentPayload leave(String realm, String username) {
        String path = DIR + "/leave.json";
        java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("realm", realm);
        m.put("username", username);
        return new AgentPayload().write(path, json(m), "0600").command(120, AGENT, "leave", path);
    }

    private static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new CloudRuntimeException("Cannot render the agent request", e);
        }
    }
}
