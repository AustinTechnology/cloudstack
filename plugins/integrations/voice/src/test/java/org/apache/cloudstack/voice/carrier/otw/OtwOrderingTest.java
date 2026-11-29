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
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.voice.carrier.CarrierOrderResult;
import org.apache.cloudstack.voice.carrier.CarrierQuote;
import org.junit.Test;

/** The ordering facet over scripted portal pages: quote shapes, the one confirm POST, and what never gets sent. */
public class OtwOrderingTest {
    private static final OtwSession.Budget NO_BUDGET = p -> { };

    private static OtwSession session(FakeOtwTransport t) {
        OtwSession.Config c = new OtwSession.Config();
        c.username = "svc-user";
        c.password = "s3cret-pw";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        return new OtwSession(c, t, NO_BUDGET);
    }

    private static FakeOtwTransport portal() {
        return portal("ordering_quote_geo.html");
    }

    private static FakeOtwTransport portal(String geoQuotePage) {
        return new FakeOtwTransport().loginOk()
                .on("GET", "/voice/ordering/suburb_lookup", FakeOtwTransport.json(FakeOtwTransport.resource("suburb_lookup.json")))
                .on("GET", "/voice/ordering/json_locations", FakeOtwTransport.json(FakeOtwTransport.resource("ordering_locations.json")))
                .on("GET", "/voice/ordering/indial", FakeOtwTransport.html("/voice/ordering/indial", FakeOtwTransport.resource("ordering_form_page.html")))
                .on("GET", "/voice/ordering/special_indial", FakeOtwTransport.html("/voice/ordering/special_indial", FakeOtwTransport.resource("ordering_form_page.html")))
                .on("POST", "/voice/ordering/indial", FakeOtwTransport.html("/voice/ordering/indial", FakeOtwTransport.resource(geoQuotePage)))
                .on("POST", "/voice/ordering/special_indial", FakeOtwTransport.html("/voice/ordering/special_indial", FakeOtwTransport.resource("ordering_quote_1300.html")));
    }

    @Test
    public void suburbsAndLocationsAreParsed() {
        OtwOrdering o = new OtwOrdering(session(portal()));
        List<Map<String, String>> s = o.suburbLookup("PERTH");
        assertEquals(2, s.size());
        assertEquals("PERTH WA 6000", s.get(0).get("value"));
        assertEquals("PERTH-1", s.get(0).get("szu"));
        List<Map<String, String>> l = o.emergencyLocations("");
        assertEquals("101897", l.get(0).get("id"));
        assertEquals("Austin Technology SUBIACO, WA", l.get(0).get("text"));
    }

    @Test
    public void geographicQuotePostsTheFormFieldsAndReadsPriceAndConfirmForm() {
        FakeOtwTransport t = portal();
        CarrierQuote q = new OtwOrdering(session(t)).quoteGeographic("perth wa 6000", "101897", 10);
        FakeOtwTransport.Seen post = t.last("POST", "/voice/ordering/indial");
        assertEquals("cafe0001", post.get("csrf_token"));
        assertEquals("PERTH-1", post.get("szu"));
        assertEquals("PERTH WA 6000", post.get("suburb"));
        assertEquals("101897", post.get("ipnd_location"));
        assertEquals("10", post.get("range_size"));
        assertEquals("2.20", q.pricePerMonth);
        assertNull(q.setupFee);
        assertEquals(10, q.rangeSize);
        assertEquals("/voice/ordering/indial_confirm", q.confirmAction);
        // the confirm fields are replayed with the session's own token, so the scraped one is not kept
        assertEquals(4, q.confirmFields.size());
        for (String[] f : q.confirmFields) {
            assertFalse(f[0].equals("csrf_token"));
        }
        assertEquals(0, t.count("POST", "/voice/ordering/indial_confirm"));
    }

    @Test
    public void unknownSuburbAndBadRangeAreRefusedBeforeAnyPost() {
        FakeOtwTransport t = portal();
        OtwOrdering o = new OtwOrdering(session(t));
        try {
            o.quoteGeographic("NOWHERE WA 1", "101897", 1);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("not found"));
        }
        try {
            o.quoteGeographic("PERTH WA 6000", "101897", 5);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("1, 10 or 100"));
        }
        assertEquals(0, t.count("POST", "/voice/ordering/indial"));
    }

    @Test
    public void aQuoteWithoutAPriceIsRefused() {
        FakeOtwTransport t = portal("ordering_quote_noprice.html");
        try {
            new OtwOrdering(session(t)).quoteGeographic("PERTH WA 6000", "101897", 1);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("no price"));
        }
    }

    @Test
    public void specialQuoteMatchesTheContractNumbers() {
        FakeOtwTransport t = portal();
        CarrierQuote q = new OtwOrdering(session(t)).quoteSpecial("1300");
        assertEquals("11.00", q.pricePerMonth);
        assertEquals("82.50", q.setupFee);
        assertEquals("/voice/ordering/special_indial_confirm", q.confirmAction);
        assertEquals("1300", t.last("POST", "/voice/ordering/special_indial").get("indial_type"));
        try {
            new OtwOrdering(session(t)).quoteSpecial("1900");
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("1300 and 1800"));
        }
    }

    @Test
    public void confirmIsOnePostWithTheFieldsAndReturnsTheNumber() {
        FakeOtwTransport t = portal().on("POST", "/voice/ordering/indial_confirm", FakeOtwTransport.html("/voice/ordering/indial_confirm", FakeOtwTransport.resource("ordering_confirm_ok.html")));
        OtwOrdering o = new OtwOrdering(session(t));
        CarrierQuote q = o.quoteGeographic("PERTH WA 6000", "101897", 10);
        CarrierOrderResult r = o.confirm(q);
        assertEquals("61862884915", r.numbers);
        assertEquals(1, t.count("POST", "/voice/ordering/indial_confirm"));
        FakeOtwTransport.Seen post = t.last("POST", "/voice/ordering/indial_confirm");
        assertEquals("cafe0001", post.get("csrf_token"));
        assertEquals("PERTH-1", post.get("szu"));
        assertEquals("10", post.get("range_size"));
    }

    @Test
    public void aRangeOrderNamesItsPattern() {
        FakeOtwTransport t = portal().on("POST", "/voice/ordering/indial_confirm", FakeOtwTransport.html("/voice/ordering/indial_confirm", FakeOtwTransport.resource("ordering_confirm_range.html")));
        OtwOrdering o = new OtwOrdering(session(t));
        assertEquals("6186170507#", o.confirm(o.quoteGeographic("PERTH WA 6000", "101897", 10)).numbers);
    }

    @Test
    public void aRefusalFromThePortalIsAPlainFailureNotAnUnknownOutcome() {
        FakeOtwTransport t = portal().on("POST", "/voice/ordering/indial_confirm", FakeOtwTransport.html("/voice/ordering/indial_confirm", FakeOtwTransport.resource("ordering_confirm_refused.html")));
        OtwOrdering o = new OtwOrdering(session(t));
        CarrierQuote q = o.quoteGeographic("PERTH WA 6000", "101897", 10);
        try {
            o.confirm(q);
            fail();
        } catch (OtwOrdering.OutcomeUnknown e) {
            fail("the portal said no: nothing was ordered");
        } catch (OtwException e) {
            assertEquals("Insufficient credit to place this order.", e.getMessage());
        }
        assertEquals(1, t.count("POST", "/voice/ordering/indial_confirm"));
    }

    @Test
    public void anHttpErrorOnTheConfirmIsAnUnknownOutcomeAndIsNeverRetried() {
        FakeOtwTransport t = portal().on("POST", "/voice/ordering/indial_confirm", new OtwTransport.Response(500, "/voice/ordering/indial_confirm", "text/html", "oops".getBytes()));
        OtwOrdering o = new OtwOrdering(session(t));
        CarrierQuote q = o.quoteGeographic("PERTH WA 6000", "101897", 10);
        try {
            o.confirm(q);
            fail();
        } catch (OtwOrdering.OutcomeUnknown e) {
            assertTrue(e.getMessage().contains("may have been sent"));
        }
        assertEquals(1, t.count("POST", "/voice/ordering/indial_confirm"));
    }

    @Test
    public void aTransportFailureOnTheConfirmIsAnUnknownOutcome() {
        FakeOtwTransport t = portal();
        OtwTransport failing = r -> {
            if (r.path.equals("/voice/ordering/indial_confirm")) {
                throw new IOException("connection reset");
            }
            return t.execute(r);
        };
        OtwSession.Config c = new OtwSession.Config();
        c.username = "u";
        c.password = "p";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        OtwOrdering o = new OtwOrdering(new OtwSession(c, failing, NO_BUDGET));
        CarrierQuote q = o.quoteGeographic("PERTH WA 6000", "101897", 10);
        try {
            o.confirm(q);
            fail();
        } catch (OtwOrdering.OutcomeUnknown e) {
            assertTrue(e.getMessage().contains("connection reset"));
        }
    }

    @Test
    public void confirmNeverPostsToAnAddressThePageMadeUp() {
        FakeOtwTransport t = portal();
        OtwOrdering o = new OtwOrdering(session(t));
        CarrierQuote q = o.quoteGeographic("PERTH WA 6000", "101897", 1);
        q.confirmAction = "/voice/indial/61862884915/cancel";
        try {
            o.confirm(q);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("unexpected order address"));
        }
        assertEquals(0, t.count("POST", "/voice/indial/61862884915/cancel"));
    }
}
