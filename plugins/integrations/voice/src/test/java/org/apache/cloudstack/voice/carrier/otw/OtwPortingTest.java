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
package org.apache.cloudstack.voice.carrier.otw;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.cloudstack.voice.carrier.CarrierPort;
import org.junit.Test;

/** The porting facet: the list rows (the whole PAF, from the real redacted record) and the details page. Read only. */
public class OtwPortingTest {
    private static final OtwSession.Budget NO_BUDGET = p -> { };

    private static OtwSession session(FakeOtwTransport t) {
        OtwSession.Config c = new OtwSession.Config();
        c.username = "svc-user";
        c.password = "s3cret-pw";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        return new OtwSession(c, t, NO_BUDGET);
    }

    private static String listJson() {
        return "{\"count\":1,\"draw\":1,\"recordsTotal\":1,\"recordsFiltered\":1,\"results\":[" + FakeOtwTransport.resource("porting_list_record.json") + "]}";
    }

    @Test
    public void aListRowKeepsTheLabelsAndNoPaf() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk().on("GET", "/voice/porting_in/json_completed_list", FakeOtwTransport.json(listJson()));
        List<CarrierPort> l = new OtwPorting(session(t)).list("completed");
        assertEquals(1, l.size());
        OtwPorting.Port p = (OtwPorting.Port) l.get(0);
        assertEquals("89888", p.carrierPortId);
        assertEquals("Completed", p.status);
        assertEquals("C", p.portType);
        assertEquals("Virtutel", p.losingCarrier);
        assertEquals("2023-08-01 10:49:37", p.lastUpdated);
        assertEquals("2023-08-01 10:00:00", p.followupDate);
        assertNull("the list has no numbers: they come from the details page", p.numbers);
        // the PAF's personal fields are not part of the DTO at all
        for (Field f : OtwPorting.Port.class.getFields()) {
            String n = f.getName().toLowerCase();
            assertFalse(n, n.contains("abn") || n.contains("email") || n.contains("contact") || n.contains("address") || n.contains("auth") || n.contains("account"));
        }
    }

    @Test(expected = OtwException.class)
    public void anUnknownListIsRefused() {
        new OtwPorting(session(new FakeOtwTransport().loginOk())).list("all");
    }

    @Test
    public void theDetailsPageGivesTheHistoryNewestFirstAndTheNumbersButNotTheContact() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk().on("GET", "/voice/porting_in/details/89888",
                new OtwTransport.Response(200, "/voice/porting_in/details/89888", "text/html", FakeOtwTransport.resource("porting_details.html").getBytes(StandardCharsets.UTF_8)));
        OtwPorting.Port p = (OtwPorting.Port) new OtwPorting(session(t)).get("89888");
        assertEquals(4, p.history.size());
        assertEquals("2026-11-20 10:49", p.history.get(0)[0]);
        assertEquals("Completed", p.history.get(0)[1]);
        assertEquals("Porting process completed: 611300285562", p.history.get(1)[2]);
        assertEquals("Awaiting Upstream - Date Assigned", p.history.get(2)[1]);
        assertEquals("Cutover submitted", p.history.get(2)[2]);
        assertEquals("Awaiting NetSIP", p.history.get(3)[1]);
        assertEquals("Completed", p.status);
        assertEquals("611300285562,0861690000-0861690099", p.numbers);
        assertFalse("the contact's mobile number must never be taken for a port number", p.numbers.contains("0412345678"));
    }

    @Test
    public void numbersFallBackToTheCompletionNoteWhenThePageHasNoNumbersBlock() {
        List<String[]> h = new java.util.ArrayList<>();
        h.add(new String[] {"2026-11-20 10:49", "Completed", "Porting process completed: 0861690000-0861690099"});
        assertEquals("0861690000-0861690099", OtwPorting.numbers("<html>Contact 0412345678</html>", h));
    }

    @Test
    public void aLongStretchBetweenTheLabelAndTheFilesIsNotTheNumbersBlock() {
        StringBuilder sb = new StringBuilder("<h3>Numbers</h3><p>");
        for (int i = 0; i < 60; i++) {
            sb.append("filler text ");
        }
        sb.append("0861690000</p><h3>Uploaded files</h3>");
        assertNull(OtwPorting.numbers(sb.toString(), new java.util.ArrayList<>()));
    }

    @Test
    public void aDetailsIdMustBeNumeric() {
        try {
            new OtwPorting(session(new FakeOtwTransport().loginOk())).get("1/../../x");
            org.junit.Assert.fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("Not a port id"));
        }
    }
}
