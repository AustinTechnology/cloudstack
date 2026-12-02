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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class PreflightResultTest {
    private static String check(String name, String target, boolean ok, String detail) {
        return "{\"name\":\"" + name + "\"" + (target == null ? "" : ",\"target\":\"" + target + "\"") + ",\"ok\":" + ok + (detail == null ? "" : ",\"detail\":\"" + detail + "\"") + "}";
    }

    private static PreflightResult parse(String... checks) {
        return PreflightResult.parse("{\"checks\":[" + String.join(",", checks) + "]}", "corp.example.com", "10.1.0.5");
    }

    @Test
    public void allPassingChecksPass() {
        PreflightResult r = parse(check("dns.srv", null, true, "2 DCs"), check("tcp.88", "10.0.0.1", true, null), check("time.skew", null, true, "1s"));
        assertTrue(r.passed());
        assertEquals("all 3 checks passed", r.summary());
        assertNull(r.checks.get(0).fix);
    }

    @Test
    public void aFailedCheckGetsAPlainEnglishFixNamingTheGatewayAndTheController() {
        PreflightResult r = parse(check("tcp.88", "10.0.0.1", false, "timed out"), check("tcp.389", "10.0.0.1", true, null), check("time.skew", null, false, "400s"),
                check("dns.srv", null, false, "NXDOMAIN"), check("ldap.ping", "10.0.0.1", false, null), check("join.secure_channel", null, false, null));
        assertFalse(r.passed());
        assertEquals("Open TCP 88 from 10.1.0.5 to 10.0.0.1 over the VPN", r.checks.get(0).fix);
        assertTrue(r.checks.get(2).fix.contains("5 minutes"));
        assertTrue(r.checks.get(3).fix.contains("_ldap._tcp.dc._msdcs.corp.example.com"));
        assertTrue(r.checks.get(4).fix.contains("TCP 389"));
        assertTrue(r.checks.get(5).fix.contains("join it again"));
        assertTrue(r.summary(), r.summary().startsWith("5 of 6 checks failed: tcp.88 10.0.0.1 (timed out)"));
    }

    @Test
    public void withoutAGatewayAddressTheFixNamesTheNetwork() {
        PreflightResult r = PreflightResult.parse("{\"checks\":[" + check("tcp.445", "10.0.0.2", false, null) + "]}", "corp.example.com", null);
        assertEquals("Open TCP 445 from the file server's network to 10.0.0.2 over the VPN", r.checks.get(0).fix);
    }

    @Test
    public void unreadableOutputIsRefused() {
        for (String bad : new String[] {null, "", "not json", "{}", "{\"checks\":[]}", "{\"checks\":[{\"ok\":true}]}"}) {
            assertThrows(bad, IllegalStateException.class, () -> PreflightResult.parse(bad, "corp.example.com", null));
        }
    }

    @Test
    public void joinedStateFollowsTheControllersThatAnswerKerberosAndLdap() {
        List<String> dcs = List.of("10.0.0.1", "10.0.0.2");
        assertEquals("joined", parse(check("tcp.88", "10.0.0.1", true, null), check("tcp.389", "10.0.0.1", true, null), check("tcp.88", "10.0.0.2", true, null),
                check("tcp.389", "10.0.0.2", true, null), check("tcp.3268", "10.0.0.2", false, null)).stateForJoined(dcs));
        assertEquals("degraded", parse(check("tcp.88", "10.0.0.1", true, null), check("tcp.389", "10.0.0.1", true, null), check("tcp.88", "10.0.0.2", false, null),
                check("tcp.389", "10.0.0.2", false, null)).stateForJoined(dcs));
        assertEquals("unreachable", parse(check("tcp.88", "10.0.0.1", false, null), check("tcp.389", "10.0.0.1", true, null), check("tcp.88", "10.0.0.2", false, null),
                check("tcp.389", "10.0.0.2", false, null)).stateForJoined(dcs));
        assertEquals("degraded", parse(check("tcp.88", "10.0.0.1", true, null), check("tcp.389", "10.0.0.1", true, null), check("tcp.88", "10.0.0.2", true, null),
                check("tcp.389", "10.0.0.2", true, null), check("join.secure_channel", null, false, null)).stateForJoined(dcs));
        assertNull(parse(check("dns.srv", null, true, null)).stateForJoined(dcs));
    }
}
