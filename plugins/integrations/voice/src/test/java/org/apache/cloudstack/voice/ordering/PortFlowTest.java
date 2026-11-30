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
package org.apache.cloudstack.voice.ordering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.voice.carrier.CarrierPort;
import org.apache.cloudstack.voice.carrier.CarrierPorting;
import org.apache.cloudstack.voice.carrier.otw.OtwException;
import org.apache.cloudstack.voice.carrier.otw.OtwPorting;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.VoiceNumberService;
import org.junit.Before;
import org.junit.Test;

/** The port mirror: new ports, status changes, the completion step for a linked port, and the retry when it cannot finish. */
public class PortFlowTest {
    static class MemPorts implements PortRow.Repo {
        final List<PortRow> rows = new ArrayList<>();

        @Override
        public PortRow find(long providerId, String carrierPortId) {
            return rows.stream().filter(r -> r.carrierPortId.equals(carrierPortId)).findFirst().orElse(null);
        }

        @Override
        public PortRow findByUuid(String uuid) {
            return rows.stream().filter(r -> r.uuid.equals(uuid)).findFirst().orElse(null);
        }

        @Override
        public void insert(PortRow r) {
            r.id = rows.size() + 1;
            rows.add(r);
        }

        @Override
        public void saveSeen(PortRow r) {
        }

        @Override
        public void saveTimeline(PortRow r) {
        }

        @Override
        public void saveLink(PortRow r) {
        }

        @Override
        public void markApplied(PortRow r) {
        }

        @Override
        public List<PortRow> list(Long domainId) {
            return rows;
        }

        @Override
        public List<PortRow> pendingCompletion(long providerId) {
            List<PortRow> out = new ArrayList<>();
            for (PortRow r : rows) {
                if (r.domainId != null && r.completionApplied == null && r.completed()) {
                    out.add(r);
                }
            }
            return out;
        }

        @Override
        public List<PortRow> withoutNumbers(long providerId, int limit) {
            List<PortRow> out = new ArrayList<>();
            for (PortRow r : rows) {
                if (r.numbers == null && out.size() < limit) {
                    out.add(r);
                }
            }
            return out;
        }
    }

    MemPorts repo;
    HistoryService history;
    AssignmentService assignments;
    VoiceNumberService numberService;
    VoiceAlerts alerts;
    CarrierPorting porting;
    PortFlow flow;
    List<CarrierPort> active;

    @Before
    public void setUp() {
        repo = new MemPorts();
        history = mock(HistoryService.class);
        assignments = mock(AssignmentService.class);
        when(assignments.resolve(any(SubjectType.class), anyString(), any(Instant.class))).thenReturn(null);
        numberService = mock(VoiceNumberService.class);
        alerts = mock(VoiceAlerts.class);
        porting = mock(CarrierPorting.class);
        active = new ArrayList<>();
        when(porting.list("active")).thenAnswer(inv -> active);
        when(porting.list("inactive")).thenReturn(Collections.emptyList());
        when(porting.list("completed")).thenReturn(Collections.emptyList());
        flow = new PortFlow(repo, history, assignments, numberService, alerts, Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC));
    }

    private static OtwPorting.Port port(String id, String status) {
        OtwPorting.Port p = new OtwPorting.Port();
        p.carrierPortId = id;
        p.status = status;
        p.portType = "A";
        p.description = "Main number";
        p.losingCarrier = "Telstra";
        return p;
    }

    private void details(String id, String numbers, String... eventStatus) {
        OtwPorting.Port d = port(id, eventStatus.length == 0 ? "Completed" : eventStatus[0]);
        d.numbers = numbers;
        d.history.add(new String[] {"2026-12-01 09:00", d.status, "Porting process completed: " + numbers});
        when(porting.get(id)).thenReturn(d);
    }

    @Test
    public void aNewPortIsMirroredWithoutPii() {
        active.add(port("500", "Awaiting NetSIP"));
        details("500", "611300285562", "Awaiting NetSIP");
        flow.sync(1, porting, false);
        PortRow r = repo.find(1, "500");
        assertNotNull(r);
        assertEquals("Awaiting NetSIP", r.status);
        assertEquals("611300285562", r.numbers);
        assertTrue(r.timelineJson.contains("Awaiting NetSIP"));
        verify(history).record(eq("port"), eq(r.uuid), eq("VOICE.PORT.SEEN"), anyString(), any());
        // only the active list is read on an ordinary run
        verify(porting, never()).list("completed");
    }

    @Test
    public void aFullRunReadsAllThreeLists() {
        flow.sync(1, porting, true);
        verify(porting).list("active");
        verify(porting).list("inactive");
        verify(porting).list("completed");
    }

    @Test
    public void aStatusChangeIsRecordedOnce() {
        active.add(port("500", "Awaiting NetSIP"));
        details("500", "611300285562", "Awaiting NetSIP");
        flow.sync(1, porting, false);
        active.clear();
        active.add(port("500", "Awaiting Upstream"));
        flow.sync(1, porting, false);
        flow.sync(1, porting, false);
        verify(history, times(1)).record(eq("port"), anyString(), eq("VOICE.PORT.STATUS"), org.mockito.ArgumentMatchers.contains("Awaiting NetSIP to Awaiting Upstream"), any());
        assertEquals("Awaiting Upstream", repo.find(1, "500").status);
    }

    @Test
    public void aCompletedUnlinkedPortRaisesANoticeAndTouchesNothing() {
        active.add(port("500", "Awaiting Upstream"));
        details("500", "611300285562");
        flow.sync(1, porting, false);
        active.clear();
        active.add(port("500", "Completed"));
        flow.sync(1, porting, false);
        verify(alerts).raise(org.mockito.ArgumentMatchers.contains("500 completed"), org.mockito.ArgumentMatchers.contains("not linked"));
        verify(assignments, never()).assign(any(), any(), anyString(), anyLong(), anyBoolean(), any(), any());
    }

    @Test
    public void aLinkedPortIsAssignedAndRoutedWhenItCompletes() {
        active.add(port("500", "Awaiting Upstream"));
        details("500", "611300285562");
        flow.sync(1, porting, false);
        PortRow r = repo.find(1, "500");
        r.domainId = 7L;
        r.completionRoutingJson = "[{\"type\":\"TRUNK\",\"target\":\"76778\"}]";
        active.clear();
        active.add(port("500", "Completed"));
        flow.sync(1, porting, false);
        verify(assignments).assign(eq(SubjectType.DID), eq(1L), eq("611300285562"), eq(7L), eq(false), any(Instant.class), any());
        verify(numberService).route(eq("611300285562"), anyList(), any());
        assertNotNull(r.completionApplied);
        // once applied it is not repeated
        flow.sync(1, porting, false);
        verify(numberService, times(1)).route(anyString(), anyList(), any());
    }

    @Test
    public void aRouteThatFailsIsRetriedAndReportedOnce() {
        active.add(port("500", "Awaiting Upstream"));
        details("500", "611300285562");
        flow.sync(1, porting, false);
        PortRow r = repo.find(1, "500");
        r.domainId = 7L;
        r.completionRoutingJson = "[{\"type\":\"TRUNK\",\"target\":\"76778\"}]";
        doThrow(new OtwException("DID not on the account yet")).when(numberService).route(anyString(), anyList(), any());
        active.clear();
        active.add(port("500", "Completed"));
        flow.sync(1, porting, false);
        flow.sync(1, porting, false);
        assertNull(r.completionApplied);
        verify(numberService, times(2)).route(anyString(), anyList(), any());
        verify(alerts, times(1)).raise(org.mockito.ArgumentMatchers.contains("needs attention"), anyString());
        // it works on the next try
        org.mockito.Mockito.reset(numberService);
        flow.sync(1, porting, false);
        assertNotNull(r.completionApplied);
    }

    @Test
    public void aLinkedPortWithNoKnownNumbersWaitsInsteadOfGuessing() {
        active.add(port("500", "Completed"));
        when(porting.get("500")).thenReturn(port("500", "Completed"));
        flow.sync(1, porting, false);
        PortRow r = repo.find(1, "500");
        r.domainId = 7L;
        flow.sync(1, porting, false);
        verify(assignments, never()).assign(any(), any(), anyString(), anyLong(), anyBoolean(), any(), any());
        assertNull(r.completionApplied);
        assertEquals(Arrays.asList(), NumberKeys.keys(r.numbers));
    }

    @Test
    public void notesAreForAdministratorsOnly() {
        String json = PortFlow.timelineJson(Collections.singletonList(new String[] {"2026-12-01 09:00", "Completed", "internal chatter"}));
        assertTrue(PortFlow.timeline(json, true).get(0).containsKey("note"));
        assertTrue(!PortFlow.timeline(json, false).get(0).containsKey("note"));
    }
}
