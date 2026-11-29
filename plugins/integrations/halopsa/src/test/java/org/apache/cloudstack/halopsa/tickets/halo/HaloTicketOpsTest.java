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
package org.apache.cloudstack.halopsa.tickets.halo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.spi.Reconciler;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.CreateResult;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.ResolveResult;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The Halo write shapes of the tickets lane against a mocked writer and client: payloads, the reconcile reads, and when a ticket may be auto-resolved. */
public class HaloTicketOpsTest {
    private static final ObjectMapper M = new ObjectMapper();
    private HaloWriter writer;
    private HaloClient client;
    private HaloTicketOps ops;
    private Rule rule;

    @Before
    public void setUp() {
        writer = mock(HaloWriter.class);
        client = mock(HaloClient.class);
        ops = new HaloTicketOps(writer, client, Collections::emptyList, () -> 2);
        rule = new Rule().setId(1).setUuid("aaaaaaaa-1").setName("host").setTicketTypeId(27).setSlaId(3).setPriorityId(2).setTeam("System Alerts");
    }

    private static JsonNode json(String s) {
        try {
            return M.readTree(s);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private HaloWriteIntent submitted(OutboxState state, Long id) {
        ArgumentCaptor<HaloWriteIntent> c = ArgumentCaptor.forClass(HaloWriteIntent.class);
        when(writer.submit(c.capture())).thenReturn(new HaloWriteResult(1, "u", state, id, "m"));
        ops.create(rule, new Target(12L, 55L, false, null), new Signal("alert", "1", "ALERT.COMPUTE.HOST", "s", "c", Instant.now()), "cs:aaaaaaaa:p1-hv01", "[Austin Cloud] Host down", "<p>d</p>", false);
        return c.getValue();
    }

    @Test
    public void theTicketCreateIsOneTicketKeyedByTheDedupeKey() throws Exception {
        HaloWriteIntent i = submitted(OutboxState.verified, 77L);
        assertEquals(Feature.TICKETS, i.getFeature());
        assertEquals("POST", i.getMethod());
        assertEquals("Tickets", i.getPath());
        assertEquals("ticket:cs:aaaaaaaa:p1-hv01", i.getNaturalKey());
        JsonNode body = json(i.getPayloadJson());
        assertTrue(body.isArray() && body.size() == 1);
        JsonNode t = body.get(0);
        assertEquals(12, t.get("client_id").asInt());
        assertEquals(55, t.get("site_id").asInt());
        assertEquals(27, t.get("tickettype_id").asInt());
        assertEquals(3, t.get("sla_id").asInt());
        assertEquals(2, t.get("priority_id").asInt());
        assertEquals("System Alerts", t.get("team").asText());
        assertEquals("cs:aaaaaaaa:p1-hv01", t.get("third_party_id_string").asText());
        assertEquals(2, t.get("source").asInt());
        assertFalse(t.has("assets"));
    }

    @Test
    public void writerStatesMapToCreateResults() {
        for (Object[] c : new Object[][] {{OutboxState.verified, CreateResult.Kind.CREATED}, {OutboxState.no_change, CreateResult.Kind.CREATED}, {OutboxState.dry_run, CreateResult.Kind.DRY_RUN},
            {OutboxState.unknown, CreateResult.Kind.PENDING}, {OutboxState.rejected, CreateResult.Kind.PENDING}, {OutboxState.planned, CreateResult.Kind.PENDING}}) {
            when(writer.submit(any())).thenReturn(new HaloWriteResult(1, "u", (OutboxState) c[0], 5L, "m"));
            CreateResult r = ops.create(rule, new Target(12L, null, false, null), new Signal("alert", "1", "n", "s", "c", Instant.now()), "k", "sum", "d", false);
            assertEquals(c[0].toString(), c[1], r.getKind());
            if (r.getKind() == CreateResult.Kind.PENDING) {
                assertEquals(null, r.getTicketId());
            }
        }
    }

    @Test
    public void theReconcileReadFindsAnOpenTicketOfTheSameKeyAndIgnoresOthers() {
        HaloWriteIntent i = submitted(OutboxState.verified, 77L);
        Reconciler rec = i.getReconciler();
        ArgumentCaptor<Map<String, String>> params = ArgumentCaptor.forClass(Map.class);
        when(client.page(eq("Tickets"), params.capture(), eq("tickets"), anyInt(), any())).thenReturn(new PagedResult(
                Arrays.asList(json("{\"id\":5,\"third_party_id_string\":\"cs:other\"}"), json("{\"id\":6,\"third_party_id_string\":\"cs:aaaaaaaa:p1-hv01\"}")), false, 2));
        Reconciler.Before b = rec.before(client);
        assertEquals(Reconciler.Before.Action.NO_CHANGE, b.getAction());
        assertEquals(Long.valueOf(6), b.getExistingId());
        assertEquals("cs:aaaaaaaa:p1-hv01", params.getValue().get("third_party_id_string"));
        assertEquals("true", params.getValue().get("open_only"));
        when(client.page(eq("Tickets"), anyMap(), eq("tickets"), anyInt(), any())).thenReturn(new PagedResult(Arrays.asList(json("{\"id\":5,\"third_party_id_string\":\"cs:other\"}")), false, 1));
        assertEquals(Reconciler.Before.Action.CREATE, rec.before(client).getAction());
        when(client.page(eq("Tickets"), anyMap(), eq("tickets"), anyInt(), any())).thenReturn(new PagedResult(new ArrayList<>(), true, -1));
        try {
            rec.before(client);
            throw new AssertionError("an incomplete lookup must not be read as 'no ticket'");
        } catch (HaloApiException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void theReadbackChecksKeyAndClient() {
        Reconciler rec = submitted(OutboxState.verified, 77L).getReconciler();
        when(client.getById(eq("Tickets"), eq(77L), any(), any())).thenReturn(json("{\"id\":77,\"client_id\":12,\"third_party_id_string\":\"cs:aaaaaaaa:p1-hv01\"}"));
        assertTrue(rec.after(client, json("{\"id\":77}")).isOk());
        when(client.getById(eq("Tickets"), eq(77L), any(), any())).thenReturn(json("{\"id\":77,\"client_id\":99,\"third_party_id_string\":\"cs:aaaaaaaa:p1-hv01\"}"));
        assertFalse(rec.after(client, json("{\"id\":77}")).isOk());
        assertFalse(rec.after(client, json("{}")).isOk());
    }

    @Test
    public void aNoteCarriesAMarkerTheReconcilerLooksFor() throws Exception {
        ArgumentCaptor<HaloWriteIntent> c = ArgumentCaptor.forClass(HaloWriteIntent.class);
        when(writer.submit(c.capture())).thenReturn(new HaloWriteResult(1, "u", OutboxState.verified, 3L, "m"));
        ops.addNote(new Link().setHaloTicketId(77L).setDedupeKey("k"), "Re-occurred 2 times", false);
        JsonNode a = json(c.getValue().getPayloadJson()).get(0);
        assertEquals(77, a.get("ticket_id").asInt());
        assertTrue(a.get("hiddenfromuser").asBoolean());
        assertTrue(a.get("note").asText().matches("Re-occurred 2 times \\[cs:[0-9a-f]{8}\\]"));
        String marker = a.get("note").asText().replaceAll(".*(\\[cs:[0-9a-f]{8}\\])", "$1");
        when(client.page(eq("Actions"), anyMap(), eq("actions"), anyInt(), any())).thenReturn(new PagedResult(Arrays.asList(json("{\"note\":\"x " + marker + "\"}")), false, 1));
        assertEquals(Reconciler.Before.Action.NO_CHANGE, c.getValue().getReconciler().before(client).getAction());
        when(client.page(eq("Actions"), anyMap(), eq("actions"), anyInt(), any())).thenReturn(new PagedResult(new ArrayList<>(), false, 0));
        assertEquals(Reconciler.Before.Action.CREATE, c.getValue().getReconciler().before(client).getAction());
    }

    @Test
    public void aLinkWithoutATicketHasNothingToNoteOrResolve() {
        ops.addNote(new Link(), "n", false);
        assertEquals(ResolveResult.DRY_RUN, ops.resolve(new Link(), rule, "r"));
        verify(writer, org.mockito.Mockito.never()).submit(any());
    }

    private void ticketWith(String ticket, String actions) {
        when(client.getById(eq("Tickets"), eq(77L), any(), any(CallClass.class))).thenReturn(json(ticket));
        List<JsonNode> list = new ArrayList<>();
        for (JsonNode n : json(actions)) {
            list.add(n);
        }
        when(client.page(eq("Actions"), anyMap(), eq("actions"), anyInt(), any())).thenReturn(new PagedResult(list, false, list.size()));
    }

    private static final String AUTO = "[{\"who_agentid\":0,\"actionby_application_id\":\"app-1\",\"note\":\"Opened\"},{\"who_agentid\":0,\"actionby_application_id\":\"app-1\",\"note\":\"[cs:12345678]\"}]";

    @Test
    public void anUntouchedOpenTicketIsResolvedWithAPrivateAction() throws Exception {
        ticketWith("{\"id\":77,\"dateclosed\":null}", AUTO);
        ArgumentCaptor<HaloWriteIntent> c = ArgumentCaptor.forClass(HaloWriteIntent.class);
        when(writer.submit(c.capture())).thenReturn(new HaloWriteResult(1, "u", OutboxState.verified, 3L, "m"));
        assertEquals(ResolveResult.RESOLVED, ops.resolve(new Link().setHaloTicketId(77L), rule.setResolveStatusId(9), "Recovered"));
        JsonNode a = json(c.getValue().getPayloadJson()).get(0);
        assertEquals(9, a.get("new_status").asInt());
        assertTrue(a.get("hiddenfromuser").asBoolean());
        assertEquals("ticket.resolve", c.getValue().getOperation());
    }

    @Test
    public void aTicketAnAgentWorkedIsNotClosedOnlyNoted() throws Exception {
        ticketWith("{\"id\":77,\"dateclosed\":null}", "[{\"who_agentid\":0,\"actionby_application_id\":\"app-1\"},{\"who_agentid\":5,\"actionby_application_id\":\"\",\"note\":\"looking\"}]");
        ArgumentCaptor<HaloWriteIntent> c = ArgumentCaptor.forClass(HaloWriteIntent.class);
        when(writer.submit(c.capture())).thenReturn(new HaloWriteResult(1, "u", OutboxState.verified, 3L, "m"));
        assertEquals(ResolveResult.LEFT_OPEN_NOTED, ops.resolve(new Link().setHaloTicketId(77L), rule, "Recovered"));
        JsonNode a = json(c.getValue().getPayloadJson()).get(0);
        assertFalse(a.has("new_status"));
        assertTrue(a.get("hiddenfromuser").asBoolean());
    }

    @Test
    public void aCustomerReplyCountsAsTouched() {
        assertFalse(HaloTicketOps.untouched(Arrays.asList(json("{\"who_agentid\":0,\"actionby_application_id\":null,\"who_type\":0}"))));
        assertTrue(HaloTicketOps.untouched(Arrays.asList(json("{\"who_agentid\":0,\"actionby_application_id\":\"app\"}"))));
        assertTrue(HaloTicketOps.untouched(Collections.emptyList()));
    }

    @Test
    public void aTicketClosedOrDeletedInHaloIsReportedAsSuch() {
        ticketWith("{\"id\":77,\"dateclosed\":\"2026-11-29T01:00:00\"}", "[]");
        assertEquals(ResolveResult.CLOSED_IN_HALO, ops.resolve(new Link().setHaloTicketId(77L), rule, "r"));
        when(client.getById(eq("Tickets"), eq(77L), any(), any(CallClass.class))).thenReturn(null);
        assertEquals(ResolveResult.CLOSED_IN_HALO, ops.resolve(new Link().setHaloTicketId(77L), rule, "r"));
        verify(writer, org.mockito.Mockito.never()).submit(any());
    }

    @Test
    public void aHaloFailureWhileResolvingLeavesTheLinkAlone() {
        when(client.getById(eq("Tickets"), eq(77L), any(), any(CallClass.class))).thenThrow(new HaloApiException(500, "boom"));
        assertEquals(ResolveResult.FAILED, ops.resolve(new Link().setHaloTicketId(77L), rule, "r"));
    }
}
