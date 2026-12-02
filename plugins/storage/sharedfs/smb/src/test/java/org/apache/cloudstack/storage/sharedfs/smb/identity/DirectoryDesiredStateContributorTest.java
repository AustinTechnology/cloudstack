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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredState;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class DirectoryDesiredStateContributorTest {
    private static DirectoryDesiredStateContributor contributor(String group) {
        DirectoryStore store = mock(DirectoryStore.class);
        when(store.adminGroup(5L)).thenReturn(group);
        DirectoryDesiredStateContributor c = new DirectoryDesiredStateContributor();
        ReflectionTestUtils.setField(c, "store", store);
        return c;
    }

    @SuppressWarnings("unchecked")
    @Test
    public void theDirectorySectionCarriesTheWholeDirectoryAndNoCredential() {
        FileServer s = new FileServer();
        s.id = 5;
        s.uuid = "u";
        s.hostname = "FS01";
        s.realm = "corp.example.com";
        s.ou = "OU=Servers";
        s.netbiosDomain = "CORP";
        s.directoryState = "joined";
        s.dnsServers = "10.0.0.1, 10.0.0.2";
        DesiredState d = new DesiredState(s);
        d.section("directory", Map.of("realm", "x", "ou", "y"));
        contributor("CORP\\File Admins").contribute(s, d);

        Map<String, Object> m = (Map<String, Object>) d.sections().get("directory");
        assertEquals("corp.example.com", m.get("realm"));
        assertEquals("OU=Servers", m.get("ou"));
        assertEquals("CORP", m.get("netbiosDomain"));
        assertEquals("joined", m.get("state"));
        assertEquals(List.of("10.0.0.1", "10.0.0.2"), m.get("dcs"));
        assertEquals("CORP\\File Admins", m.get("adminGroup"));
        assertFalse(d.toJson().toLowerCase().contains("password"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void aServerThatNeverJoinedGetsEmptyValues() {
        FileServer s = new FileServer();
        s.id = 5;
        s.uuid = "u";
        s.hostname = "FS01";
        DesiredState d = new DesiredState(s);
        contributor(null).contribute(s, d);
        Map<String, Object> m = (Map<String, Object>) d.sections().get("directory");
        assertEquals("", m.get("realm"));
        assertEquals("", m.get("adminGroup"));
        assertEquals("not_joined", m.get("state"));
        assertEquals(List.of(), m.get("dcs"));
    }
}
