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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.util.List;

import org.junit.Test;

public class DirectoryRulesTest {
    @Test
    public void realmNeedsTwoLabelsAndIsLowerCased() {
        assertEquals("corp.example.com", DirectoryRules.realm("  Corp.Example.COM "));
        for (String bad : new String[] {null, "", "corp", "corp..com", "-corp.com", "corp.com.", "co rp.com", "corp.com\nx", "a_b.example.com"}) {
            assertThrows(bad, IllegalArgumentException.class, () -> DirectoryRules.realm(bad));
        }
    }

    @Test
    public void ouIsOptionalAndRefusesShellAndQuoteCharacters() {
        assertNull(DirectoryRules.ou(null));
        assertNull(DirectoryRules.ou("  "));
        assertEquals("OU=Servers,DC=corp,DC=example", DirectoryRules.ou("OU=Servers,DC=corp,DC=example"));
        assertEquals("Servers/Files", DirectoryRules.ou("Servers/Files"));
        for (String bad : new String[] {"a;b", "a\"b", "a\\b", "a$b", "a`b", "a|b", "a\nb"}) {
            assertThrows(bad, IllegalArgumentException.class, () -> DirectoryRules.ou(bad));
        }
        assertThrows(IllegalArgumentException.class, () -> DirectoryRules.ou("x".repeat(256)));
    }

    @Test
    public void usernameAcceptsTheThreeFormsOnly() {
        assertEquals("svc-join", DirectoryRules.username("svc-join"));
        assertEquals("svc@corp.example.com", DirectoryRules.username("svc@corp.example.com"));
        assertEquals("CORP\\svc", DirectoryRules.username("CORP\\svc"));
        for (String bad : new String[] {null, "", "  ", "a/b", "a:b", "a%b", "a,b", "a\nb"}) {
            assertThrows(bad, IllegalArgumentException.class, () -> DirectoryRules.username(bad));
        }
    }

    @Test
    public void passwordIsOnlyCheckedNeverChangedOrEchoed() {
        assertEquals(" Sp ace!\"'$ ", DirectoryRules.password(" Sp ace!\"'$ "));
        for (String bad : new String[] {null, "", "a\nb", "a\rb", "a\0b", "x".repeat(256)}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> DirectoryRules.password(bad));
            if (bad != null && bad.length() > 1) {
                assertEquals(false, e.getMessage().contains(bad));
            }
        }
    }

    @Test
    public void adminGroupIsOptional() {
        assertNull(DirectoryRules.adminGroup(null));
        assertEquals("CORP\\File Admins", DirectoryRules.adminGroup("CORP\\File Admins"));
        assertThrows(IllegalArgumentException.class, () -> DirectoryRules.adminGroup("a;b"));
        assertThrows(IllegalArgumentException.class, () -> DirectoryRules.adminGroup("x".repeat(129)));
    }

    @Test
    public void oneToFourControllers() {
        assertEquals(List.of("10.0.0.1"), DirectoryRules.controllers(List.of("10.0.0.1")));
        assertThrows(IllegalArgumentException.class, () -> DirectoryRules.controllers(List.of()));
        assertThrows(IllegalArgumentException.class, () -> DirectoryRules.controllers(null));
        assertThrows(IllegalArgumentException.class, () -> DirectoryRules.controllers(List.of("1", "2", "3", "4", "5")));
    }
}
