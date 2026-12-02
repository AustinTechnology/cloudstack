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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.apache.cloudstack.storage.sharedfs.smb.core.DesiredState;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class SharesDesiredStateContributorTest {
    private static FileShare share(String name, String state, Long quota) {
        FileShare s = new FileShare();
        s.name = name;
        s.path = "/srv/shares/" + name;
        s.state = state;
        s.quotaBytes = quota;
        s.description = null;
        s.acl = new Acl(List.of("Domain Admins"), List.of("Staff"), List.of());
        s.aclGeneration = 3;
        return s;
    }

    @Test
    public void emitsLiveSharesAsItemsAndDeletingOnesAsRemoveAndLeavesFailedOnesOut() throws Exception {
        ShareStore store = mock(ShareStore.class);
        FileServer server = new FileServer();
        server.id = 7;
        when(store.listForServer(7)).thenReturn(List.of(share("A", FileShare.READY, 5L << 20), share("B", FileShare.CREATING, null), share("C", FileShare.DELETING, null),
                share("D", FileShare.FAILED, null)));
        SharesDesiredStateContributor c = new SharesDesiredStateContributor();
        ReflectionTestUtils.setField(c, "store", store);
        DesiredState state = new DesiredState(server);
        c.contribute(server, state);

        JsonNode doc = new ObjectMapper().readTree(state.toJson());
        JsonNode shares = doc.get("shares");
        assertEquals(1, shares.get("version").asInt());
        assertEquals(2, shares.get("items").size());
        JsonNode a = shares.get("items").get(0);
        assertEquals("A", a.get("name").asText());
        assertEquals("/srv/shares/A", a.get("path").asText());
        assertEquals("", a.get("description").asText());
        assertTrue(a.get("abe").asBoolean());
        assertEquals(5L << 20, a.get("quotaBytes").asLong());
        assertEquals(3, a.get("aclGeneration").asInt());
        assertEquals("Staff", a.get("acl").get("change").get(0).asText());
        assertFalse("no quota, no key", shares.get("items").get(1).has("quotaBytes"));
        assertEquals(1, shares.get("remove").size());
        assertEquals("C", shares.get("remove").get(0).asText());
    }

    @Test
    public void aServerWithoutSharesStillGetsAnEmptySectionSoTheAgentKnowsTheContract() throws Exception {
        ShareStore store = mock(ShareStore.class);
        when(store.listForServer(1)).thenReturn(List.of());
        SharesDesiredStateContributor c = new SharesDesiredStateContributor();
        ReflectionTestUtils.setField(c, "store", store);
        FileServer server = new FileServer();
        server.id = 1;
        DesiredState state = new DesiredState(server);
        c.contribute(server, state);
        Map<String, Object> section = (Map<String, Object>) state.sections().get("shares");
        assertEquals(0, ((List<?>) section.get("items")).size());
        assertEquals(0, ((List<?>) section.get("remove")).size());
    }
}
