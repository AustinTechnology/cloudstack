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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.PagedResult;
import org.apache.cloudstack.halopsa.tickets.engine.TicketText;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** No outbound Halo ticket payload says "CloudStack" (Damian's naming rule: "Austin Cloud"); ids such as the dedupe key {@code cs:...} are not text. */
public class NoCloudStackInHaloPayloadsTest {
    @Test
    public void ticketCreateNoteAndResolvePayloadsSayAustinCloud() throws Exception {
        HaloWriter writer = mock(HaloWriter.class);
        HaloClient client = mock(HaloClient.class);
        List<HaloWriteIntent> sent = new ArrayList<>();
        when(writer.submit(any())).thenAnswer(inv -> {
            sent.add(inv.getArgument(0));
            return new HaloWriteResult(1, "u", OutboxState.verified, 77L, "m");
        });
        when(client.getById(eq("Tickets"), anyLong(), any(), any())).thenReturn(new ObjectMapper().readTree("{\"id\":77,\"dateclosed\":null}"));
        when(client.page(eq("Actions"), anyMap(), eq("actions"), anyInt(), any())).thenReturn(new PagedResult(new ArrayList<>(), false, 0));
        HaloTicketOps ops = new HaloTicketOps(writer, client, Collections::emptyList, () -> 2);
        Rule rule = new Rule().setId(1).setUuid("aaaaaaaa-1").setName("host").setTicketTypeId(27).setSlaId(3).setPriorityId(2).setTeam("System Alerts").setResolveStatusId(9);
        Signal s = new Signal("alert", "1", "ALERT.COMPUTE.HOST", "Host down", "The host stopped answering", Instant.now());
        String summary = TicketText.summary(rule, s);
        assertTrue(summary, summary.startsWith("[Austin Cloud] "));
        ops.create(rule, new Target(12L, 55L, false, null), s, "cs:aaaaaaaa:p1-hv01", summary, TicketText.details(rule, s, Instant.now()), false);
        ops.addNote(new Link().setHaloTicketId(77L).setDedupeKey("cs:aaaaaaaa:p1-hv01"), "Re-occurred 2 times", false);
        ops.resolve(new Link().setHaloTicketId(77L), rule, "Recovered");
        ops.addAction(77L, "portal reply", false, "alice (Austin Cloud portal)", null, null, null);
        assertTrue("create, note, resolve and portal reply were sent: " + sent.size(), sent.size() >= 4);
        for (HaloWriteIntent i : sent) {
            assertFalse(i.getOperation() + ": " + i.getPayloadJson(), i.getPayloadJson().toLowerCase().contains("cloudstack"));
        }
    }
}
