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
package org.apache.cloudstack.voice.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.LimitType;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.VoiceBudgetException;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.junit.Test;

/** Small pure-logic checks: budget priorities, write guard modes and allowlist, limits, redaction and the shape of the schema files. */
public class CoreLogicTest {

    // ---------------------------------------------------------------- budget

    @Test
    public void usersAreServedBeforePollersWhenTheBudgetIsTight() {
        AtomicLong clock = new AtomicLong(0);
        CallBudget b = new CallBudget(() -> 20, clock::get, ms -> clock.addAndGet(ms));
        // drain to the nightly reserve: nightly needs 1 + 10 tokens, registrations 1 + 4, users 1
        int taken = 0;
        while (b.waitMsFor(CallPriority.NIGHTLY) == 0) {
            taken++;
        }
        assertEquals("nightly work stops with half the burst left", 10, taken);
        assertTrue(b.waitMsFor(CallPriority.LIST) <= 0);
        assertTrue(b.waitMsFor(CallPriority.REGISTRATIONS) <= 0);
        for (int i = 0; i < 20; i++) {
            if (b.waitMsFor(CallPriority.USER_WRITE) > 0) {
                break;
            }
        }
        // users can take tokens that pollers cannot, and a poller then skips quietly
        try {
            b.acquire(CallPriority.REGISTRATIONS);
            fail();
        } catch (VoiceBudgetException expected) {
            assertTrue(expected.getMessage().contains("REGISTRATIONS"));
        }
    }

    @Test
    public void theBudgetRefillsAtThePerMinuteRate() {
        AtomicLong clock = new AtomicLong(0);
        CallBudget b = new CallBudget(() -> 20, clock::get, ms -> clock.addAndGet(ms));
        for (int i = 0; i < 20; i++) {
            b.acquire(CallPriority.USER_READ);
        }
        long before = clock.get();
        b.acquire(CallPriority.USER_READ);
        assertTrue("one more request waits about 3 s (20 per minute)", clock.get() - before >= 2900 && clock.get() - before <= 3100);
    }

    // ---------------------------------------------------------------- write guard

    private static WriteGuardImpl guard(Map<Area, String> modes, String allowlist) {
        return new WriteGuardImpl(modes::get, () -> allowlist);
    }

    @Test
    public void writeGuardOffRefusesDryrunRecordsLiveSends() {
        Map<Area, String> m = new HashMap<>();
        m.put(Area.NUMBERS, "off");
        try {
            guard(m, "").check(Area.NUMBERS, Arrays.asList("did:61862884915"));
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getMessage().contains("voice.numbers.mode=off"));
        }
        m.put(Area.NUMBERS, "dryrun");
        assertEquals(WriteGuard.Verdict.RECORD_ONLY, guard(m, "").check(Area.NUMBERS, Arrays.asList("x")));
        m.put(Area.NUMBERS, "live");
        assertEquals(WriteGuard.Verdict.SEND, guard(m, "").check(Area.NUMBERS, Arrays.asList("x")));
        assertEquals("a typo never enables writes", Mode.OFF, Mode.parse("liev"));
        assertEquals("an unset key is off", Mode.OFF, guard(new HashMap<>(), "").mode(Area.PBX));
    }

    @Test
    public void theLabAllowlistRefusesAnythingNotListedInLiveMode() {
        Map<Area, String> m = new HashMap<>();
        m.put(Area.NUMBERS, "live");
        String list = "trunk:76778, did:61862884915 ,dialplan:6002";
        WriteGuardImpl g = guard(m, list);
        assertEquals(WriteGuard.Verdict.SEND, g.check(Area.NUMBERS, Arrays.asList("trunk:76778", "DID:61862884915")));
        try {
            g.check(Area.NUMBERS, Arrays.asList("trunk:76778", "did:61861705399"));
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getMessage().contains("did:61861705399 is not on voice.write.allowlist"));
        }
        m.put(Area.NUMBERS, "dryrun");
        assertEquals("dryrun records whatever the target", WriteGuard.Verdict.RECORD_ONLY, g.check(Area.NUMBERS, Arrays.asList("did:61861705399")));
    }

    // ---------------------------------------------------------------- limits

    private static class FixedLimits extends LimitServiceImpl {
        final Map<LimitType, Long> max = new HashMap<>();
        final Map<LimitType, Long> used = new HashMap<>();

        @Override
        public long max(long domainId, LimitType type) {
            return max.getOrDefault(type, -1L);
        }

        @Override
        protected long count(long domainId, LimitType type) {
            return used.getOrDefault(type, 0L);
        }
    }

    @Test
    public void limitsRefuseOnlyOverTheMaximumAndUnlimitedIsMinusOne() {
        FixedLimits l = new FixedLimits();
        l.check(7, LimitType.TRUNKS, 100);
        l.max.put(LimitType.TRUNKS, 5L);
        l.used.put(LimitType.TRUNKS, 4L);
        l.check(7, LimitType.TRUNKS, 1);
        try {
            l.check(7, LimitType.TRUNKS, 2);
            fail();
        } catch (ServerApiException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("has 4 of 5 trunks") && e.getMessage().contains("voice.limit.trunks"));
        }
        l.check(7, LimitType.TRUNKS, 0);
        assertEquals(Long.valueOf(4), l.usage(7).get(LimitType.TRUNKS));
    }

    // ---------------------------------------------------------------- redaction

    @Test
    public void redactMasksSecretsInJsonAndFormText() {
        String json = Redact.text("{\"activation.code\":\"ABC-123\",\"administrator\":{\"new_password\":\"Zm9vYmFy\"},\"name\":\"pbx1\",\"api_secret\":\"s\\\"x\"}");
        assertFalse(json, json.contains("ABC-123") || json.contains("Zm9vYmFy") || json.contains("s\\\"x"));
        assertTrue(json.contains("\"name\":\"pbx1\""));
        String form = Redact.text("username=u&password=hunter2&sip_user_password=NEW-pass-2&alias=a");
        assertEquals("username=u&password=***&sip_user_password=***&alias=a", form);
        assertEquals(null, Redact.text(null));
    }

    // ---------------------------------------------------------------- schema files

    @Test
    public void everyAreaHasASchemaFileAndTheCoreFileIsPlainIdempotentCreateTables() {
        assertEquals(Arrays.asList("core", "numbers", "ordering", "rating", "cdr", "pbx", "phones"), Arrays.asList(SchemaInstaller.AREAS));
        for (String area : SchemaInstaller.AREAS) {
            assertTrue(area + " schema file is on the classpath", SchemaInstaller.readResource(SchemaInstaller.resourceOf(area)) != null);
        }
        // a lane's file is either still an empty placeholder or filled with plain idempotent CREATE TABLEs (no drop, no alter)
        for (String area : Arrays.asList("numbers", "ordering", "rating", "cdr", "pbx", "phones")) {
            for (String s : SchemaInstaller.statements(SchemaInstaller.readResource(SchemaInstaller.resourceOf(area)))) {
                String t = s.trim();
                // lane files may also seed rows (rating: offerings, category rules), guarded by the lane's own idempotency checks
                assertTrue(area + ": " + t, t.startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`voice_") || t.startsWith("INSERT INTO `cloud`.`voice_"));
                assertFalse(area + ": " + t, t.toLowerCase().startsWith("drop ") || t.toLowerCase().startsWith("alter "));
            }
        }
        List<String> stmts = SchemaInstaller.statements(SchemaInstaller.readResource(SchemaInstaller.resourceOf("core")));
        assertEquals(7, stmts.size());
        for (String s : stmts) {
            String t = s.trim();
            assertTrue(t, t.startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`voice_"));
            assertFalse(t, t.toLowerCase().contains("drop ") || t.toLowerCase().contains("alter "));
        }
        String all = String.join("\n", stmts);
        for (String table : Arrays.asList("voice_provider", "voice_assignment", "voice_event", "voice_job", "voice_sync_cursor", "voice_pbx", "voice_pbx_extension")) {
            assertTrue(table, all.contains("`" + table + "`"));
        }
        // credentials are encrypted columns; SIP passwords have no column anywhere (D14)
        assertFalse(all.toLowerCase().contains("sip_password") || all.toLowerCase().contains("sip_user_password"));
        assertTrue(all.contains("`password_enc`") && all.contains("`api_secret_enc`") && all.contains("`admin_password_enc`"));
    }
}
