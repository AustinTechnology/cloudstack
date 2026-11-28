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

package org.apache.cloudstack.dns.cloudflare;

import java.util.List;

import org.apache.cloudstack.dns.DnsRecord;
import org.apache.cloudstack.dns.DnsServer;
import org.apache.cloudstack.dns.DnsZone;
import org.apache.cloudstack.dns.exception.DnsProviderException;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CloudflareProxyTest {
    private static final String ACCOUNT = "a".repeat(32), ZONE = "b".repeat(32), ID = "c".repeat(32);
    private final ObjectMapper json = new ObjectMapper();
    private final DnsServer server = mock(DnsServer.class);
    private final DnsZone zone = mock(DnsZone.class);
    private final ObjectNode row = json.createObjectNode().put("id", ID).put("name", "www.example.org").put("type", "A")
            .put("ttl", 1).put("content", "192.0.2.1").put("proxiable", true).put("proxied", false).put("comment", "keep");
    private final DnsRecord record = new DnsRecord("www", DnsRecord.RecordType.A, null, 1);
    private int patches;
    private ObjectNode sent;
    private final CloudflareProvider provider = new CloudflareProvider() {
        @Override
        JsonNode request(DnsServer s, String method, String path, ObjectNode body) {
            ObjectNode response = json.createObjectNode();
            if (path.equals("/zones/" + ZONE)) {
                assertEquals("GET", method);
                response.putObject("result").put("id", ZONE).put("name", "example.org").putObject("account").put("id", ACCOUNT);
            } else {
                assertEquals("/zones/" + ZONE + "/dns_records/" + ID, path);
                if (method.equals("PATCH")) { sent = body.deepCopy(); patches++; row.setAll(body); }
                else { assertEquals("GET", method); }
                response.set("result", row.deepCopy());
            }
            return response;
        }
    };

    @Before
    public void bind() {
        when(zone.getName()).thenReturn("example.org");
        when(zone.getExternalReference()).thenReturn(ZONE);
        when(server.getDetail("zone." + ZONE)).thenReturn("true");
        when(server.getPort()).thenReturn(443);
        when(server.getUrl()).thenReturn("https://api.cloudflare.com/client/v4/accounts/" + ACCOUNT);
        record.setExternalId(ID);
    }

    @Test
    public void optsInToCustomerScope() {
        assertTrue(provider.supportsCustomerScope());
    }

    @Test
    public void proxyOnlyPatchInBothDirections() throws Exception {
        for (boolean wanted : new boolean[]{true, false}) {
            record.setRequestedProxied(wanted);
            provider.updateRecord(server, zone, record);
            assertEquals(json.createObjectNode().put("proxied", wanted), sent);
            assertEquals(Boolean.valueOf(wanted), record.getProxied());
            assertEquals(Boolean.TRUE, record.getProxiable());
            assertEquals("keep", row.path("comment").asText());
        }
        assertEquals(2, patches);
    }

    @Test
    public void normalEditLeavesProxyAlone() throws Exception {
        row.put("proxied", true);
        record.setContents(List.of("192.0.2.2"));
        provider.updateRecord(server, zone, record);
        assertFalse(sent.has("proxied"));
        assertEquals(Boolean.TRUE, record.getProxied());
    }

    private void assertRefused() throws Exception {
        record.setRequestedProxied(true);
        try { provider.updateRecord(server, zone, record); fail("unexpected mutation"); }
        catch (DnsProviderException expected) { assertEquals(0, patches); }
    }

    @Test
    public void refusesIneligibleLockedAndUnsupportedRecordsBeforeWriting() throws Exception {
        row.put("proxiable", false); assertRefused();
        row.put("proxiable", true).put("locked", true); assertRefused();
        row.put("locked", false).put("type", "TXT"); record.setType(DnsRecord.RecordType.TXT); assertRefused();
    }
}
