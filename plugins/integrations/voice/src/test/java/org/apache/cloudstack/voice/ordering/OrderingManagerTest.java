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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.ordering.api.response.VoicePortResponse;
import org.apache.cloudstack.voice.spi.VoiceAccess;
import org.junit.Before;
import org.junit.Test;

import com.cloud.domain.dao.DomainDao;

/** Who sees what: the ordering commands refuse everyone but a Root Admin, and a customer sees only the ports of its own domain, without the carrier's notes. */
public class OrderingManagerTest {
    private OrderingManagerImpl mgr;
    private VoiceAccess access;
    private PortFlowTest.MemPorts ports;

    private static void set(Object o, String field, Object v) throws Exception {
        Field f = OrderingManagerImpl.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(o, v);
    }

    @Before
    public void setUp() throws Exception {
        mgr = new OrderingManagerImpl();
        access = mock(VoiceAccess.class);
        ports = new PortFlowTest.MemPorts();
        set(mgr, "access", access);
        set(mgr, "ports", ports);
        set(mgr, "domainDao", mock(DomainDao.class));
        PortRow own = row("p-own", "500", 7L);
        own.timelineJson = PortFlow.timelineJson(java.util.Collections.singletonList(new String[] {"2026-12-01 09:00", "Awaiting Upstream", "internal chatter about the customer"}));
        ports.insert(own);
        ports.insert(row("p-other", "501", 8L));
        ports.insert(row("p-unlinked", "502", null));
    }

    private static PortRow row(String uuid, String carrierId, Long domain) {
        PortRow p = new PortRow();
        p.uuid = uuid;
        p.carrierPortId = carrierId;
        p.status = "Awaiting Upstream";
        p.listState = "active";
        p.numbers = "611300285562";
        p.description = "Customer's main number, ABN 12 345";
        p.losingCarrier = "Telstra";
        p.followupDate = "2026-12-02 10:00:00";
        p.completionRoutingJson = "[{\"type\":\"TRUNK\",\"target\":\"76778\"}]";
        p.domainId = domain;
        p.statusChanged = Instant.now();
        return p;
    }

    @Test
    public void aCustomerSeesOnlyItsOwnPortsAndNoCarrierNotes() {
        when(access.isRootAdmin()).thenReturn(false);
        when(access.mayRead(7L)).thenReturn(true);
        List<VoicePortResponse> out = mgr.listPorts(null, null, null, false);
        assertEquals(1, out.size());
        VoicePortResponse r = out.get(0);
        assertEquals("p-own", get(r, "id"));
        assertEquals("611300285562", get(r, "numbers"));
        assertNull("description is for administrators", get(r, "description"));
        assertNull(get(r, "losingCarrier"));
        assertNull(get(r, "followupDate"));
        assertNull(get(r, "completionRouting"));
        String timeline = (String) get(r, "timeline");
        assertTrue(timeline.contains("Awaiting Upstream"));
        assertFalse("the carrier's notes are not for customers", timeline.contains("chatter"));
    }

    @Test
    public void anAdministratorSeesEverythingIncludingUnlinkedPorts() {
        when(access.isRootAdmin()).thenReturn(true);
        List<VoicePortResponse> out = mgr.listPorts(null, null, null, false);
        assertEquals(3, out.size());
        VoicePortResponse own = out.stream().filter(p -> "p-own".equals(get(p, "id"))).findFirst().get();
        assertEquals("Telstra", get(own, "losingCarrier"));
        assertTrue(((String) get(own, "timeline")).contains("chatter"));
        assertTrue(((String) get(own, "description")).contains("main number"));
    }

    @Test
    public void aCustomerCannotReadAnotherDomainsPortByIdOrAnUnlinkedOne() {
        when(access.isRootAdmin()).thenReturn(false);
        when(access.mayRead(7L)).thenReturn(true);
        assertEquals(0, mgr.listPorts("p-other", null, null, false).size());
        assertEquals(0, mgr.listPorts("p-unlinked", null, null, false).size());
        assertEquals(1, mgr.listPorts("p-own", null, null, false).size());
    }

    private static void refused(String what, Callable<?> call) throws Exception {
        try {
            call.call();
            fail(what + " must be refused");
        } catch (ServerApiException e) {
            assertEquals(what, ApiErrorCode.ACCOUNT_ERROR, e.getErrorCode());
        }
    }

    @Test
    public void everyOrderingCommandButThePortListRefusesANonAdmin() throws Exception {
        when(access.isRootAdmin()).thenReturn(false);
        refused("listSuburbs", () -> mgr.listSuburbs("perth", null));
        refused("listLocations", () -> mgr.listLocations("", null));
        refused("quote", () -> mgr.quote("geographic", "d", "PERTH WA 6000", "1", 1, null));
        refused("order", () -> mgr.order("q", "1.00", null));
        refused("finishOrder", () -> mgr.finishOrder("q", null));
        refused("listOrders", () -> mgr.listOrders(null, null, null));
        refused("linkPort", () -> mgr.linkPort("p-own", "d", null));
        refused("cancelNumber", () -> mgr.cancelNumber("61862884915", "61862884915", null));
    }

    private static Object get(Object r, String field) {
        try {
            Field f = r.getClass().getDeclaredField(field);
            f.setAccessible(true);
            return f.get(r);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(field, e);
        }
    }
}
