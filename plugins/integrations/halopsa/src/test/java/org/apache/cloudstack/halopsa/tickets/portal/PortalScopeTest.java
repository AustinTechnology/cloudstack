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
package org.apache.cloudstack.halopsa.tickets.portal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketActionResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketResponse;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Customer scope rules of DESIGN section 3.3 that do not need a database: the client re-check on every fetched ticket, visible types, hidden notes. */
public class PortalScopeTest {
    private static final ObjectMapper M = new ObjectMapper();

    private static JsonNode json(String s) {
        try {
            return M.readTree(s);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static PortalService.Scope scope(boolean root, boolean domainAdmin, Long... clients) {
        PortalService.Scope s = new PortalService.Scope();
        s.root = root;
        s.domainAdmin = domainAdmin;
        s.clients.addAll(Arrays.asList(clients));
        return s;
    }

    private final PortalService portal = new PortalService();

    @Test
    public void aTicketOfAnotherClientIsNeverVisibleToACustomer() {
        JsonNode other = json("{\"id\":1,\"client_id\":999,\"tickettype_id\":33}");
        assertFalse(portal.visible(scope(false, true, 716L), other, null));
        assertFalse(portal.visible(scope(false, false, 716L), other, null));
        // not even through a link that claims to be customer-visible
        assertFalse(portal.visible(scope(false, true, 716L), other, new Link().setCustomerVisible(true)));
    }

    @Test
    public void aDomainAdminSeesVisibleTypesAndCustomerVisibleAlertTickets() {
        PortalService.Scope s = scope(false, true, 716L);
        assertTrue(portal.visible(s, json("{\"id\":1,\"client_id\":716,\"tickettype_id\":33}"), null));
        assertTrue(portal.visible(s, json("{\"id\":1,\"client_id\":716,\"tickettype_id\":4}"), null));
        // an Alert (27) ticket is internal unless its link says customer-visible
        JsonNode alert = json("{\"id\":2,\"client_id\":716,\"tickettype_id\":27}");
        assertFalse(portal.visible(s, alert, null));
        assertFalse(portal.visible(s, alert, new Link().setCustomerVisible(false).setOrigin("alert")));
        assertTrue(portal.visible(s, alert, new Link().setCustomerVisible(true).setOrigin("alert")));
        // a ticket the customer opened from the portal is theirs whatever its type
        assertTrue(portal.visible(s, alert, new Link().setOrigin("portal")));
    }

    @Test
    public void aRootAdminIsLimitedToTheRequestedClient() {
        JsonNode t = json("{\"id\":1,\"client_id\":716,\"tickettype_id\":27}");
        assertTrue(portal.visible(scope(true, false), t, null));
        assertTrue(portal.visible(scope(true, false, 716L), t, null));
        assertFalse(portal.visible(scope(true, false, 5L), t, null));
    }

    @Test
    public void internalNotesAreHiddenFromEveryoneButRootAdmins() {
        List<JsonNode> actions = Arrays.asList(json("{\"who\":\"Agent A\",\"note\":\"<p>public</p>\",\"hiddenfromuser\":false,\"datetime\":\"2026-11-29T01:00:00\"}"),
                json("{\"who\":\"Agent B\",\"note\":\"private\",\"hiddenfromuser\":true}"));
        List<HaloTicketActionResponse> customer = PortalService.visibleActions(actions, false);
        assertEquals(1, customer.size());
        assertEquals("Agent A", customer.get(0).getWho());
        assertEquals("public", customer.get(0).getNote());
        List<HaloTicketActionResponse> admin = PortalService.visibleActions(actions, true);
        assertEquals(2, admin.size());
        assertTrue(admin.get(1).getHidden());
    }

    @Test
    public void responseMapsHaloSentinelsAndOpenState() {
        HaloTicketResponse open = PortalService.toResponse(json("{\"id\":9,\"summary\":\"s\",\"status_id\":1,\"status_name\":\"New\",\"client_id\":716,\"tickettype_id\":33,"
                + "\"dateoccurred\":\"2026-11-28T00:00:00\",\"dateclosed\":\"1899-12-30T00:00:00\"}"), null, null);
        assertTrue(open.getOpen());
        assertEquals("New", open.getStatus());
        assertEquals(Long.valueOf(716), open.getHaloClientId());
        assertEquals(Long.valueOf(33), open.getTicketTypeId());
        HaloTicketResponse closed = PortalService.toResponse(json("{\"id\":9,\"dateclosed\":\"2026-11-29T00:00:00\"}"), new Link().setResourceUuid("vm-1").setOrigin("portal"), null);
        assertFalse(closed.getOpen());
        assertEquals("vm-1", closed.getResourceId());
        assertNull(closed.getStatus());
    }

    @Test
    public void htmlIsReducedToText() {
        assertEquals("Hello\nworld & more", PortalService.plain("<p>Hello</p><div>world &amp; <b>more</b></div>").replace("\n\n", "\n"));
        assertNull(PortalService.plain(null));
    }
}
