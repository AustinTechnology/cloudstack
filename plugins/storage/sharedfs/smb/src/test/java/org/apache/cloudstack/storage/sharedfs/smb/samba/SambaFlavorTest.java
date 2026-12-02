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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.smb.core.AgentPayload;
import org.apache.cloudstack.storage.sharedfs.smb.core.AgentStatus;
import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredState;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.JoinRequest;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

public class SambaFlavorTest {
    private final SambaFlavor flavor = new SambaFlavor();

    private static FileServer server() {
        FileServer s = new FileServer();
        s.uuid = "u-1";
        s.hostname = "fs-acme";
        s.fqdn = "fs-acme.corp.example";
        return s;
    }

    private static String text(AgentPayload.FileWrite w) {
        return new String(w.content, StandardCharsets.UTF_8);
    }

    @Test
    public void flavourIsSambaOnBtrfs() {
        assertEquals("samba", flavor.name());
        assertEquals(SharedFS.FileSystemType.BTRFS, flavor.fsType());
        assertEquals(1, flavor.minCpu());
        assertEquals(1024, flavor.minRamMb());
    }

    @Test
    public void bootstrapShipsTheAgentThenRunsIt() {
        AgentPayload p = flavor.bootstrap(server());
        assertEquals(1, p.writes.size());
        AgentPayload.FileWrite w = p.writes.get(0);
        assertEquals(SambaAgent.AGENT, w.path);
        assertEquals("0755", w.mode);
        assertTrue(text(w).startsWith("#!/usr/bin/python3"));
        assertTrue("the guest agent writes at most 46080 bytes", w.content.length <= SambaFlavor.MAX_FILE_BYTES);
        assertEquals(List.of(SambaAgent.AGENT, "bootstrap"), p.argv);
    }

    @Test
    public void theShippedAgentVersionIsKnown() {
        assertEquals("1.0.0", flavor.agentVersion());
    }

    @Test
    public void renderWritesTheDesiredStateWithoutWorldReadAndAppliesIt() {
        DesiredState d = new DesiredState(server()).section("identity", java.util.Map.of("hostname", "fs-acme"));
        AgentPayload p = flavor.render(d);
        assertEquals(2, p.writes.size());
        assertEquals(SambaAgent.AGENT, p.writes.get(0).path);
        AgentPayload.FileWrite desired = p.writes.get(1);
        assertEquals(SambaAgent.DESIRED, desired.path);
        assertEquals("0600", desired.mode);
        assertTrue(text(desired).contains("\"hostname\":\"fs-acme\""));
        assertEquals(List.of(SambaAgent.AGENT, "apply", SambaAgent.DESIRED), p.argv);
    }

    @Test
    public void joinNeverCarriesAPasswordAndPointsAtTheSecretFile() {
        JoinRequest r = new JoinRequest();
        r.realm = "corp.example";
        r.username = "svc-join";
        r.ou = "OU=Servers,DC=corp,DC=example";
        r.adminGroup = "File Admins";
        AgentPayload p = flavor.join(server(), r);
        assertTrue(p.writes.isEmpty());
        assertEquals(List.of(SambaAgent.AGENT, "join", "--realm", "corp.example", "--user", "svc-join", "--secret-file", SambaAgent.JOIN_SECRET,
                "--ou", "OU=Servers,DC=corp,DC=example", "--admin-group", "File Admins"), p.argv);
        assertEquals("/run/fsagent/join.secret", SambaAgent.JOIN_SECRET);
        JoinRequest minimal = new JoinRequest();
        minimal.realm = "corp.example";
        minimal.username = "svc-join";
        assertFalse(flavor.join(server(), minimal).argv.contains("--ou"));
    }

    @Test
    public void statusIsReadOnly() {
        AgentPayload p = flavor.status(server());
        assertTrue(p.writes.isEmpty());
        assertEquals(List.of(SambaAgent.AGENT, "status"), p.argv);
    }

    @Test
    public void parseStatusReadsHealthCapacityAndDirectory() {
        String json = "{\"agent\":{\"version\":\"1.0.0\"},\"health\":\"degraded\",\"storage\":{\"mounted\":true,\"capacityBytes\":16106127360,\"usedBytes\":6094848},"
                + "\"directory\":{\"state\":\"unreachable\"},\"smb_sessions\":3,\"shares\":[{\"name\":\"fin\",\"state\":\"ok\"}]}";
        AgentStatus s = flavor.parseStatus(json);
        assertEquals("degraded", s.health);
        assertEquals("1.0.0", s.agentVersion);
        assertEquals(Long.valueOf(16106127360L), s.capacityBytes);
        assertEquals(Long.valueOf(6094848L), s.usedBytes);
        assertEquals("unreachable", s.directoryState);
        assertEquals(json, s.raw);
    }

    @Test
    public void parseStatusWithoutStorageLeavesCapacityEmpty() {
        AgentStatus s = flavor.parseStatus("{\"health\":\"down\",\"directory\":{\"state\":\"not_joined\"}}");
        assertEquals("down", s.health);
        assertNull(s.capacityBytes);
        assertNull(s.usedBytes);
        assertNotNull(s.raw);
    }

    @Test
    public void parseStatusRefusesSomethingThatIsNotJson() {
        try {
            flavor.parseStatus("Traceback (most recent call last)");
            fail("expected a refusal");
        } catch (CloudRuntimeException e) {
            assertFalse("the answer is not echoed", e.getMessage().contains("Traceback"));
        }
    }
}
