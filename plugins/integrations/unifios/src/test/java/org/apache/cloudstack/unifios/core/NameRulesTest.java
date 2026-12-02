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
package org.apache.cloudstack.unifios.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

/** DESIGN 2.3 and 2.4: a DNS label of 3-32 characters, reserved names, taken names, quarantine. */
public class NameRulesTest {

    private static NameRules.Reason check(String raw, Set<String> taken, Set<String> quarantined) {
        return NameRules.check(NameRules.normalise(raw), Collections.emptySet(), taken::contains, quarantined::contains);
    }

    @Test
    public void validNames() {
        for (String n : new String[] {"abc", "sc-wa", "planCare", "a1b", "a-b-c", "x2345678901234567890123456789012".substring(0, 32)}) {
            assertTrue(n, NameRules.isValid(NameRules.normalise(n)));
        }
    }

    @Test
    public void invalidNames() {
        String thirtyThree = "a" + "b".repeat(32);
        for (String n : new String[] {"", "ab", "1abc", "-abc", "abc-", "ab--cd", "ab_cd", "ab.cd", "ab cd", thirtyThree, "caf\u00e9"}) {
            assertEquals(n, NameRules.Reason.invalid, check(n, Collections.emptySet(), Collections.emptySet()));
        }
        assertEquals(32, ("a" + "b".repeat(31)).length());
        assertEquals(NameRules.Reason.ok, check("a" + "b".repeat(31), Collections.emptySet(), Collections.emptySet()));
    }

    @Test
    public void inputIsLowerCasedAndTrimmed() {
        assertEquals("alpha", NameRules.normalise("  AlPhA "));
        assertEquals(NameRules.Reason.ok, check("  AlPhA ", Collections.emptySet(), Collections.emptySet()));
        assertEquals("", NameRules.normalise(null));
    }

    @Test
    public void reservedNamesIncludingTheConfiguredOnes() {
        for (String n : new String[] {"www", "admin", "uos", "registry", "localhost", "austincloud", "Console"}) {
            assertEquals(n, NameRules.Reason.reserved, check(n, Collections.emptySet(), Collections.emptySet()));
        }
        Set<String> extra = NameRules.parseExtra(" Billing , payroll,,");
        assertEquals(NameRules.Reason.reserved, NameRules.check("billing", extra, x -> false, x -> false));
        assertEquals(NameRules.Reason.reserved, NameRules.check("payroll", extra, x -> false, x -> false));
        assertEquals(NameRules.Reason.ok, NameRules.check("finance", extra, x -> false, x -> false));
    }

    @Test
    public void takenAndQuarantinedAreDistinctAndTakenWins() {
        Set<String> taken = new HashSet<>();
        taken.add("alpha");
        Set<String> quarantined = new HashSet<>();
        quarantined.add("bravo");
        quarantined.add("alpha");
        assertEquals(NameRules.Reason.taken, check("alpha", taken, quarantined));
        assertEquals(NameRules.Reason.quarantined, check("bravo", taken, quarantined));
        assertEquals(NameRules.Reason.ok, check("charlie", taken, quarantined));
    }

    @Test
    public void invalidIsReportedBeforeReservedAndTaken() {
        Set<String> taken = new HashSet<>();
        taken.add("a");
        assertEquals(NameRules.Reason.invalid, check("a", taken, Collections.emptySet()));
    }

    @Test
    public void hostAndNamespaceAreDerivedFromTheName() {
        assertEquals("alpha.uos.austincloud.com.au", NameRules.hostname("alpha", "uos.austincloud.com.au"));
        assertEquals("uos-alpha", NameRules.namespace("alpha"));
        assertFalse(NameRules.namespace("a" + "b".repeat(31)).length() > 63);
    }
}
