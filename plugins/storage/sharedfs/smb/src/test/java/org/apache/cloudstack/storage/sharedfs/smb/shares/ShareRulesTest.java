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
package org.apache.cloudstack.storage.sharedfs.smb.shares;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.List;

import org.junit.Test;

public class ShareRulesTest {
    @Test
    public void acceptsPlainNames() {
        for (String n : new String[] {"Finance", "a", "Team-1_x.y", "9lives", "A".repeat(80)}) {
            assertEquals(n, ShareRules.name(n));
        }
    }

    @Test
    public void refusesNamesThatWouldBreakAPathOrAnSmbSection() {
        for (String n : new String[] {null, "", " ", "a b", "a/b", "a\\b", "..", ".hidden", "-x", "x.", "x$", "a;b", "a]b", "a=b", "a\nb", "A".repeat(81), "caf\u00e9"}) {
            assertThrows(n, IllegalArgumentException.class, () -> ShareRules.name(n));
        }
    }

    @Test
    public void refusesReservedNamesInAnyCase() {
        for (String n : new String[] {"global", "HOMES", "Printers", "IPC", "ADMIN", "c", "con", "NUL", "com1", "lpt9", "con.txt", "print"}) {
            assertThrows(n, IllegalArgumentException.class, () -> ShareRules.name(n));
        }
        assertEquals("console", ShareRules.name("console"));
    }

    @Test
    public void pathIsUnderTheSharesRoot() {
        assertEquals("/srv/shares/Finance", ShareRules.path("Finance"));
    }

    @Test
    public void descriptionIsTrimmedAndBoundedWithoutControlCharacters() {
        assertEquals(null, ShareRules.description(null));
        assertEquals("Team files", ShareRules.description("  Team files "));
        assertThrows(IllegalArgumentException.class, () -> ShareRules.description("x".repeat(256)));
        assertThrows(IllegalArgumentException.class, () -> ShareRules.description("line\ncomment = evil"));
    }

    @Test
    public void quotaBounds() {
        ShareRules.quota(null, 100L, 50L);
        ShareRules.quota(1L << 20, null, null);
        ShareRules.quota(5L << 30, 10L << 30, 1L << 30);
        assertThrows(IllegalArgumentException.class, () -> ShareRules.quota(1000L, null, null));
        assertThrows(IllegalArgumentException.class, () -> ShareRules.quota(11L << 30, 10L << 30, null));
        assertThrows(IllegalArgumentException.class, () -> ShareRules.quota(2L << 20, null, 3L << 20));
    }

    @Test
    public void principalsAcceptNamesDomainQualifiedNamesAndSids() {
        List<String> l = ShareRules.principals("fullcontrol", "Domain Admins, CORP\\Finance Team ,S-1-5-21-111-222-333-512,Finance Team,CORP\\Finance Team");
        assertEquals(List.of("Domain Admins", "CORP\\Finance Team", "S-1-5-21-111-222-333-512", "Finance Team"), l);
        assertEquals(List.of(), ShareRules.principals("read", ""));
        assertEquals(List.of(), ShareRules.principals("read", null));
    }

    @Test
    public void principalsAcceptNonAsciiLetters() {
        assertEquals(List.of("BL\\fsp3-B\u00fccher", "Dom\u00e4nen-Benutzer"), ShareRules.principals("change", "BL\\fsp3-B\u00fccher,Dom\u00e4nen-Benutzer"));
    }

    @Test
    public void principalsRefuseAnythingThatIsNotAnAccountName() {
        for (String p : new String[] {"a\"b", "a/b", "a\nb", "-x", "CORP\\", "x;y=z", "a'b", "<b>", "A\\B\\C"}) {
            assertThrows(p, IllegalArgumentException.class, () -> ShareRules.principals("read", p));
        }
        StringBuilder many = new StringBuilder();
        for (int i = 0; i <= ShareRules.MAX_PRINCIPALS_PER_LIST; i++) {
            many.append("g").append(i).append(',');
        }
        assertThrows(IllegalArgumentException.class, () -> ShareRules.principals("read", many.toString()));
    }

    @Test
    public void aNameInTwoListsIsRefused() {
        ShareRules.disjoint(new Acl(List.of("A"), List.of("B"), List.of("C")));
        assertThrows(IllegalArgumentException.class, () -> ShareRules.disjoint(new Acl(List.of("A"), List.of(), List.of("a"))));
    }
}
