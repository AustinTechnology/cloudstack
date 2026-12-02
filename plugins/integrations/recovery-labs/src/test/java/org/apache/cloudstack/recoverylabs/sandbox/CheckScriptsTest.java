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
package org.apache.cloudstack.recoverylabs.sandbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.apache.cloudstack.recoverylabs.sandbox.CheckScripts.Outcome;
import org.apache.cloudstack.recoverylabs.sandbox.CheckScripts.Plan;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckResult;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckSpec;
import org.junit.Test;

/** DESIGN 6.3: the text each check type sends to the verifier, and how the answer is judged. Tool output below is what iputils, nc, curl, dig and ldapsearch print. */
public class CheckScriptsTest {
    private static CheckSpec check(String type, String testIp, String... kv) {
        CheckSpec c = new CheckSpec();
        c.type = type;
        c.testIp = testIp;
        c.vmName = "web01";
        for (int i = 0; i < kv.length; i += 2) {
            c.params.put(kv[i], kv[i + 1]);
        }
        return c;
    }

    private static CheckResult judge(Plan p, int exit, String out, String err) {
        return p.judge.judge(new Outcome(exit, out, err, false));
    }

    @Test
    public void pingPassesOnOneReplyOfFive() {
        Plan p = CheckScripts.plan(check("ping", "10.1.2.15/24"));
        assertTrue(p.stdin, p.stdin.contains("H='10.1.2.15'") && p.stdin.contains("ping -c 5 -W 2"));
        CheckResult ok = judge(p, 0, "5 packets transmitted, 1 received, 80% packet loss, time 4005ms", "");
        assertTrue(ok.passed);
        assertTrue(ok.detail, ok.detail.startsWith("1 of 5 replies"));
        assertFalse(judge(p, 1, "5 packets transmitted, 0 received, 100% packet loss", "").passed);
    }

    @Test
    public void aTimeoutIsAFailureWithItsOwnMessage() {
        Plan p = CheckScripts.plan(check("tcp", "10.1.2.15", "port", "445"));
        CheckResult r = p.judge.judge(new Outcome(124, "", "", false));
        assertFalse(r.passed);
        assertTrue(r.detail, r.detail.contains("timed out"));
        assertFalse(p.judge.judge(new Outcome(0, "", "", true)).passed);
    }

    @Test
    public void tcpNeedsAPortAndPassesOnConnect() {
        try {
            CheckScripts.plan(check("tcp", "10.1.2.15"));
            fail("no port");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("port"));
        }
        Plan p = CheckScripts.plan(check("tcp", "10.1.2.15", "port", "3389"));
        assertTrue(p.stdin, p.stdin.contains("nc -z -w 5 \"$H\" 3389"));
        assertTrue(judge(p, 0, "", "").passed);
        assertFalse(judge(p, 1, "", "nc: connect to 10.1.2.15 port 3389 (tcp) failed: Connection refused").passed);
    }

    @Test
    public void httpComparesStatusAndBody() {
        Plan p = CheckScripts.plan(check("http", "10.1.2.15", "port", "8080", "path", "/health", "status", "200,204", "regex", "\"ok\":\\s*true"));
        assertTrue(p.stdin, p.stdin.contains("U='http://10.1.2.15:8080/health'") && p.stdin.contains(" -k "));
        String good = "RL_HTTP_CODE=200\nRL_RC=0\nRL_BODY_BEGIN\n{\"ok\": true}\n";
        assertTrue(judge(p, 0, good, "").passed);
        assertFalse(judge(p, 0, "RL_HTTP_CODE=500\nRL_RC=0\nRL_BODY_BEGIN\n{\"ok\": true}", "").passed);
        CheckResult wrongBody = judge(p, 0, "RL_HTTP_CODE=200\nRL_RC=0\nRL_BODY_BEGIN\n{\"ok\": false}", "");
        assertFalse(wrongBody.passed);
        assertTrue(wrongBody.detail, wrongBody.detail.contains("body does not match"));
        CheckResult refused = judge(p, 0, "RL_HTTP_CODE=000\nRL_RC=7\nRL_BODY_BEGIN\n", "curl: (7) Failed to connect");
        assertFalse(refused.passed);
        assertTrue(refused.detail, refused.detail.contains("curl exit 7"));
    }

    @Test
    public void httpTlsIsNotVerifiedByDefaultButCanBe() {
        assertTrue(CheckScripts.plan(check("http", "10.1.2.15", "scheme", "https")).stdin.contains("curl -sS -k "));
        assertFalse(CheckScripts.plan(check("http", "10.1.2.15", "scheme", "https", "verify_tls", "true")).stdin.contains("curl -sS -k"));
    }

    @Test
    public void statusLists() {
        assertTrue(CheckScripts.statusAccepted("200", 200));
        assertTrue(CheckScripts.statusAccepted("200,301-302", 302));
        assertFalse(CheckScripts.statusAccepted("200,301-302", 404));
    }

    @Test
    public void dnsNeedsNoerrorAndAnAnswer() {
        Plan p = CheckScripts.plan(check("dns", "10.1.2.10", "name", "corp.example.com", "type", "SRV"));
        assertTrue(p.stdin, p.stdin.contains("dig +time=3 +tries=1 -p 53 @\"$S\" \"$N\" SRV"));
        String ok = ";; ->>HEADER<<- opcode: QUERY, status: NOERROR, id: 1\n;; flags: qr aa rd ra; QUERY: 1, ANSWER: 2, AUTHORITY: 0";
        assertTrue(judge(p, 0, ok, "").passed);
        assertFalse(judge(p, 0, ok.replace("NOERROR", "NXDOMAIN").replace("ANSWER: 2", "ANSWER: 0"), "").passed);
        assertFalse(judge(p, 0, ok.replace("ANSWER: 2", "ANSWER: 0"), "").passed);
        assertFalse(judge(p, 9, ";; connection timed out; no servers could be reached", "").passed);
        Plan rcodeOnly = CheckScripts.plan(check("dns", "10.1.2.10", "name", "x.example.com", "answer", "false"));
        assertTrue(judge(rcodeOnly, 0, ok.replace("ANSWER: 2", "ANSWER: 0"), "").passed);
    }

    @Test
    public void ldapAsksTheRootDseAnonymously() {
        Plan p = CheckScripts.plan(check("ldap", "10.1.2.10"));
        assertTrue(p.stdin, p.stdin.contains("ldapsearch -x -H \"$U\" -b \"$BASE\" -s base"));
        assertTrue(p.stdin, p.stdin.contains("U='ldap://10.1.2.10:389'"));
        assertTrue(judge(p, 0, "dn:\nnamingContexts: DC=corp,DC=example,DC=com", "").passed);
        CheckResult down = judge(p, 255, "", "ldap_sasl_bind(SIMPLE): Can't contact LDAP server (-1)");
        assertFalse(down.passed);
        assertTrue(down.detail, down.detail.contains("Can't contact"));
        assertTrue(CheckScripts.plan(check("ldap", "10.1.2.10", "scheme", "ldaps")).stdin.contains("LDAPTLS_REQCERT=never"));
    }

    @Test
    public void aHostileParameterIsRefusedOrQuotedNeverRunAsShell() {
        for (String bad : new String[] {"1.2.3.4; reboot", "$(id)", "a b", "`id`", "x'y", "-oProxyCommand=x"}) {
            try {
                CheckScripts.plan(check("ping", bad));
                fail("accepted host " + bad);
            } catch (IllegalArgumentException e) {
                // refused
            }
        }
        try {
            CheckScripts.plan(check("http", "10.1.2.15", "url", "http://10.1.2.15/'; reboot; echo '"));
            fail("accepted a url with a quote");
        } catch (IllegalArgumentException e) {
            // refused
        }
        assertEquals("'a'\\''b'", CheckScripts.q("a'b"));
        assertEquals("'a''b'", CheckScripts.psq("a'b"));
    }

    @Test
    public void typesTheVerifierDoesNotRunAreRefused() {
        try {
            CheckScripts.plan(check("heartbeat", "10.1.2.15"));
            fail("heartbeat belongs to the driver");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("heartbeat"));
        }
    }

    @Test
    public void aScriptPlanQuotesArgumentsPutsTheBodyInAHeredocAndRunsUnderTimeout() {
        CheckSpec c = check("script", "10.1.2.15/24", "args", "--host {{ip}} --name {{vm}} it's");
        Plan p = CheckScripts.scriptPlan(c, "smb-check", 3, "echo \"$RL_IP\"\nexit 0\n", "sh", 120, false);
        assertEquals("/bin/sh", p.interpreter);
        assertTrue(p.stdin, p.stdin.contains("RL_IP='10.1.2.15'"));
        assertTrue(p.stdin, p.stdin.contains("set -- '--host' '10.1.2.15' '--name' 'web01' 'it'\\''s'"));
        assertTrue(p.stdin, p.stdin.contains("timeout -k 5 120 /bin/sh \"$F\" \"$@\" </dev/null"));
        assertTrue(p.stdin, p.stdin.contains("echo \"$RL_IP\"\nexit 0\n"));
        assertTrue(judge(p, 0, "ok", "").passed);
        CheckResult bad = judge(p, 2, "", "mount error");
        assertFalse(bad.passed);
        assertTrue(bad.detail, bad.detail.contains("script smb-check v3 exited 2"));
    }

    @Test
    public void theHeredocDelimiterNeverAppearsInTheBody() {
        CheckSpec c = check("script", "10.1.2.15");
        String body = "echo RL_EOF_\n";
        Plan p = CheckScripts.scriptPlan(c, "s", 1, body, "sh", 10, false);
        String delimiter = p.stdin.substring(p.stdin.indexOf("<<'") + 3, p.stdin.indexOf("'\n", p.stdin.indexOf("<<'")));
        assertTrue(delimiter, delimiter.startsWith("RL_EOF_") && delimiter.length() > 8);
        assertFalse(body.contains(delimiter));
    }

    @Test
    public void scriptLimitsAre64KibAndThreeHundredSeconds() {
        CheckSpec c = check("script", "10.1.2.15");
        StringBuilder big = new StringBuilder();
        while (big.length() <= CheckScripts.SCRIPT_CAP) {
            big.append("# padding padding padding padding padding\n");
        }
        try {
            CheckScripts.scriptPlan(c, "big", 1, big.toString(), "sh", 10, false);
            fail("64 KiB limit");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("64 KiB"));
        }
        assertEquals(300, CheckScripts.scriptPlan(c, "slow", 1, "true", "sh", 9999, false).timeoutSec);
        // the largest allowed body plus the wrapper still has to fit the 64 KiB Proxmox accepts
        StringBuilder fits = new StringBuilder();
        while (fits.length() < CheckScripts.SCRIPT_CAP - 500) {
            fits.append("#\n");
        }
        CheckScripts.scriptPlan(c, "fits", 1, fits.toString(), "sh", 10, false);
    }

    @Test
    public void unknownPlaceholdersAndWrongPlacesAreRefused() {
        try {
            CheckScripts.scriptPlan(check("script", "10.1.2.15", "args", "{{secret}}"), "s", 1, "true", "sh", 10, false);
            fail("unknown placeholder");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("{{secret}}"));
        }
        try {
            CheckScripts.scriptPlan(check("script", "10.1.2.15"), "ps", 1, "Get-Date", "powershell", 10, false);
            fail("powershell on the verifier");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("Windows guest"));
        }
        Plan guest = CheckScripts.scriptPlan(check("script", "10.1.2.15", "args", "a'b"), "ps", 1, "Get-Date", "powershell", 10, true);
        assertEquals("powershell.exe", guest.interpreter);
        assertTrue(guest.stdin, guest.stdin.contains("$env:RL_IP='10.1.2.15'") && guest.stdin.contains("@('a''b')"));
    }

    @Test
    public void outputIsCappedAt64Kib() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 70_000; i++) {
            s.append('x');
        }
        String capped = CheckScripts.cap(s.toString());
        assertTrue(capped.length() < 70_000);
        assertTrue(capped.endsWith("[output truncated at 64 KiB]"));
        assertEquals("short", CheckScripts.cap("short"));
    }

    @Test
    public void theVerifierTakesTheLastUsableAddressOfTheVmSubnet() {
        assertEquals("10.1.2.254/24", CheckScripts.verifierAddress("10.1.2.15", null));
        assertEquals("10.1.2.253/24", CheckScripts.verifierAddress("10.1.2.254/24", null));
        assertEquals("192.168.0.62/26", CheckScripts.verifierAddress("192.168.0.10/26", null));
        assertEquals("10.9.9.9/24", CheckScripts.verifierAddress("10.1.2.15", "10.9.9.9/24"));
        assertNull(CheckScripts.verifierAddress("fd00::5", null));
        assertNull(CheckScripts.verifierAddress("", null));
        assertNull(CheckScripts.verifierAddress("10.1.2.15/31", null));
        assertEquals("10.1.2.0/24", CheckScripts.networkOf("10.1.2.254/24"));
    }
}
