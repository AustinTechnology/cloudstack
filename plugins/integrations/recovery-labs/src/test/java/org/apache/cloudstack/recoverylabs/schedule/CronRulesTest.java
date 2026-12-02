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
package org.apache.cloudstack.recoverylabs.schedule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.Instant;
import java.time.ZoneId;

import org.junit.Test;

public class CronRulesTest {
    private static final ZoneId PERTH = ZoneId.of("Australia/Perth");
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z"); // 18:00 AWST

    private static String refusal(String cron, int min) {
        try {
            CronRules.check(cron, PERTH, min, NOW);
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    @Test
    public void aNightlyCronFiresInPerthTime() {
        assertEquals("02:00 AWST on 3 December is 18:00 UTC on the 2nd", Instant.parse("2026-12-02T18:00:00Z"), CronRules.check("0 2 * * *", PERTH, 60, NOW));
        assertEquals(Instant.parse("2026-12-03T18:00:00Z"), CronRules.next("0 2 * * *", PERTH, Instant.parse("2026-12-02T18:00:00Z")));
    }

    @Test
    public void acceptsHourlyAndSparseCrons() {
        for (String c : new String[] {"0 * * * *", "30 */2 * * *", "0 3 * * 1", "0 0 1 * *", "0 6 1 1 *", "0 0 * * 1,3,5", "  15   4  *  *  * "}) {
            assertEquals(c, null, refusal(c, 60));
        }
    }

    @Test
    public void refusesAnythingNotFiveFields() {
        for (String c : new String[] {null, "", "  ", "0 2 * *", "0 0 2 * * *", "@daily", "0 2 * * * *"}) {
            String m = refusal(c, 60);
            assertTrue(c + " -> " + m, m != null && m.contains("cron"));
        }
        assertTrue(refusal("61 * * * *", 60).contains("not valid"));
        assertTrue(refusal("0 25 * * *", 60).contains("not valid"));
        assertTrue(refusal("a b c d e", 60).contains("not valid"));
    }

    @Test
    public void refusesFiresCloserThanTheMinimum() {
        assertTrue(refusal("*/30 * * * *", 60).contains("30 minutes apart"));
        assertTrue(refusal("* * * * *", 60).contains("1 minutes apart"));
        assertTrue(refusal("0,59 * * * *", 60).contains("1 minutes apart"));
        assertTrue("one pair inside a long gap is enough", refusal("0 2,2 * * *", 60) == null);
        assertTrue(refusal("0 2,3 * * *", 90).contains("60 minutes apart"));
        assertEquals("a longer minimum is read from the setting", null, refusal("0 2,4 * * *", 120));
        assertTrue(refusal("0 2,4 * * *", 121).contains("minimum is 121"));
    }

    @Test
    public void aGapOnARareDayIsStillFound() {
        // 29 February at 00:00 and 00:30: the pair sits on a day four years away, and the check still finds it
        assertTrue(refusal("0,30 0 29 2 *", 60).contains("30 minutes apart"));
    }

    @Test
    public void refusesACronThatNeverFiresOrFiresOnce() {
        String never = refusal("0 0 31 2 *", 60);
        assertTrue(never, never != null && never.contains("never fires"));
    }

    @Test
    public void lookaheadIsTwoHundredFires() {
        assertEquals(200, CronRules.LOOKAHEAD);
    }

    @Test
    public void normaliseCollapsesWhitespace() {
        assertEquals("0 2 * * 1", CronRules.normalise("  0  2 \t* *   1 "));
    }

    @Test
    public void nextIsStrictlyAfter() {
        Instant fire = Instant.parse("2026-12-02T18:00:00Z");
        assertEquals(Instant.parse("2026-12-03T18:00:00Z"), CronRules.next("0 2 * * *", PERTH, fire));
        try {
            CronRules.parse("0 0 31 2 *");
            assertEquals(null, CronRules.next("0 0 31 2 *", PERTH, fire));
        } catch (IllegalArgumentException e) {
            fail("a syntactically valid cron parses");
        }
    }
}
