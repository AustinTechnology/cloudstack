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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import org.junit.Test;

public class AgentPayloadTest {
    @Test
    public void argumentsStayAsciiOnTheGuestAgentChannel() {
        AgentPayload p = new AgentPayload().command(60, "/usr/local/sbin/fsagent", "join", "--admin-group", "Dom\u00e4nen-Admins", "--ou", "OU=Servers,DC=corp");
        assertEquals("/usr/local/sbin/fsagent", p.argv.get(0));
        assertEquals("OU=Servers,DC=corp", p.argv.get(5));
        String enc = p.argv.get(3);
        assertTrue(enc, enc.startsWith(AgentPayload.B64));
        assertEquals("Dom\u00e4nen-Admins", new String(Base64.getDecoder().decode(enc.substring(4)), StandardCharsets.UTF_8));
        for (String a : p.argv) {
            assertTrue(a, a.chars().allMatch(c -> c >= 0x20 && c < 0x7f));
        }
    }

    @Test
    public void aValueThatLooksEncodedIsEncodedAgainAndControlCharactersToo() {
        assertEquals(List.of("x", "b64:YjY0OmFiYw==", "b64:YQpi"), new AgentPayload().command(1, "x", "b64:abc", "a\nb").argv);
    }
}
