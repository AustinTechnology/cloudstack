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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPOutputStream;

import org.apache.cloudstack.voice.spi.CallPriority;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** Login, expiry, content checks and the request rules of {@link OtwSession}, over scripted portal answers and the real OTW fixtures. */
public class OtwSessionTest {
    private static final OtwSession.Budget NO_BUDGET = p -> { };

    private static OtwSession.Config cfg() {
        OtwSession.Config c = new OtwSession.Config();
        c.username = "svc-user";
        c.password = "s3cret-pw";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        return c;
    }

    private static OtwSession session(FakeOtwTransport t) {
        return new OtwSession(cfg(), t, NO_BUDGET);
    }

    @Test
    public void loginPostsTheCsrfFromTheLoginPageAndChecksTheAccount() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk();
        OtwSession s = session(t);
        OtwSession.Whoami w = s.whoami(CallPriority.USER_READ);
        assertEquals("Austin IT (237082)", w.viewing);
        assertEquals("10624", w.netsipAccount);
        FakeOtwTransport.Seen post = t.last("POST", "/login");
        assertEquals("a1b2c3d4e5f6", post.get("csrf_token"));
        assertEquals("svc-user", post.get("username"));
        assertEquals(1, t.count("GET", "/login"));
        // the trunk page's CSRF is cached so the registration poll needs no extra GET
        assertEquals("deadbeef0102", s.csrf("/voice/sip_trunks", CallPriority.REGISTRATIONS));
        assertEquals(1, t.count("GET", "/voice/sip_trunks"));
    }

    @Test
    public void aFailedLoginReportsOnlyTheDangerBox() {
        FakeOtwTransport t = new FakeOtwTransport().on("GET", "/login", FakeOtwTransport.html("/login", FakeOtwTransport.resource("login.html")))
                .on("POST", "/login", FakeOtwTransport.html("/login", FakeOtwTransport.resource("login_failed.html")));
        try {
            session(t).page("/voice/indial", CallPriority.USER_READ);
            fail();
        } catch (OtwException e) {
            assertEquals("login failed: Invalid username or password", e.getMessage());
            assertFalse(e.getMessage().contains("s3cret-pw"));
        }
    }

    @Test
    public void threeFailedLoginsLatchTheSessionUntilReset() {
        FakeOtwTransport t = new FakeOtwTransport().on("GET", "/login", FakeOtwTransport.html("/login", FakeOtwTransport.resource("login.html")))
                .on("POST", "/login", FakeOtwTransport.html("/login", FakeOtwTransport.resource("login_failed.html")));
        OtwSession.Config c = cfg();
        c.maxLoginsPerHour = () -> 100;
        String[] locked = {null};
        OtwSession s = new OtwSession(c, t, NO_BUDGET, new OtwSession.Listener() {
            @Override
            public void loginLocked(String reason) {
                locked[0] = reason;
            }

            @Override
            public void loginOk() {
            }
        }, System::currentTimeMillis);
        for (int i = 0; i < 3; i++) {
            try {
                s.page("/x", CallPriority.USER_READ);
            } catch (OtwException expected) {
                assertTrue(expected.getMessage().startsWith("login failed"));
            }
        }
        int postsBefore = t.count("POST", "/login");
        try {
            s.page("/x", CallPriority.USER_READ);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("stopped after 3 consecutive failures"));
        }
        assertEquals("no fourth POST reaches the portal", postsBefore, t.count("POST", "/login"));
        assertNotNull(locked[0]);
    }

    @Test
    public void theHourlyLoginCapRefusesAndRecovers() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk();
        AtomicLong now = new AtomicLong(1_000_000L);
        OtwSession.Config c = cfg();
        c.maxLoginsPerHour = () -> 2;
        OtwSession s = new OtwSession(c, t, NO_BUDGET, null, now::get);
        s.login(CallPriority.USER_READ);
        s.reset();
        s.login(CallPriority.USER_READ);
        s.reset();
        try {
            s.login(CallPriority.USER_READ);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("login limit"));
        }
        now.addAndGet(3_700_000L);
        s.login(CallPriority.USER_READ);
        assertTrue(s.isLoggedIn());
    }

    @Test
    public void aMultiAccountUserIsPutOnTheProvidersAccount() {
        FakeOtwTransport t = new FakeOtwTransport()
                .on("GET", "/login", FakeOtwTransport.html("/login", FakeOtwTransport.resource("login.html")))
                .on("POST", "/login", FakeOtwTransport.html("/change_company", FakeOtwTransport.resource("change_company.html")))
                .on("GET", "/change_company", FakeOtwTransport.html("/change_company", FakeOtwTransport.resource("change_company.html")))
                .on("POST", "/change_company", FakeOtwTransport.html("/voice", "ok"))
                .on("GET", "/accounts/details", FakeOtwTransport.html("/accounts/details", FakeOtwTransport.resource("accounts_details.html")))
                .on("GET", "/voice/sip_trunks", FakeOtwTransport.html("/voice/sip_trunks", FakeOtwTransport.resource("sip_trunks.html")));
        session(t).whoami(CallPriority.USER_READ);
        FakeOtwTransport.Seen chosen = t.last("POST", "/change_company");
        assertEquals("237082", chosen.get("company_changer"));
        assertEquals("0badc0de11", chosen.get("csrf_token"));
    }

    @Test
    public void aSessionOnTheWrongAccountIsRefused() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk();
        OtwSession.Config c = cfg();
        c.netsipAccount = "99999";
        try {
            new OtwSession(c, t, NO_BUDGET).whoami(CallPriority.USER_READ);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("NetSIP account 10624, expected 99999"));
        }
        OtwSession.Config c2 = cfg();
        c2.accountRef = "114824";
        try {
            new OtwSession(c2, new FakeOtwTransport().loginOk(), NO_BUDGET).whoami(CallPriority.USER_READ);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("wrong account"));
        }
    }

    @Test
    public void aReadIsRetriedOnceAfterTheSessionExpires() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/indial", FakeOtwTransport.html("/login", "<html>login</html>"), FakeOtwTransport.html("/voice/indial", "<html>the page</html>"));
        OtwSession s = session(t);
        assertEquals("<html>the page</html>", s.page("/voice/indial", CallPriority.USER_READ));
        assertEquals("one initial login and one re-login", 2, t.count("POST", "/login"));
        assertEquals(2, t.count("GET", "/voice/indial"));
    }

    @Test
    public void aWriteIsNeverRetriedAfterExpiry() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("POST", "/voice/ordering/indial_confirm", FakeOtwTransport.html("/", "<html>home</html>"));
        OtwSession s = session(t);
        s.page("/voice/sip_trunks", CallPriority.USER_READ);
        try {
            s.send("/voice/ordering/indial_confirm", java.util.Collections.singletonList(new String[] {"csrf_token", "x"}), CallPriority.USER_WRITE);
            fail();
        } catch (OtwException.SessionExpired e) {
            assertEquals("session expired before submit; nothing sent", e.getMessage());
        }
        assertEquals("the billable POST went out exactly once", 1, t.count("POST", "/voice/ordering/indial_confirm"));
        assertTrue("the session was re-established for the next call", s.isLoggedIn());
    }

    @Test
    public void htmlWhereJsonIsExpectedIsAnErrorCarryingThePageMessage() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/reports/download_cdrs/2026-01-01/2026-03-01", FakeOtwTransport.html("/voice/reports", FakeOtwTransport.resource("html_error.html")))
                .on("GET", "/voice/indial/json_list", FakeOtwTransport.html("/x", FakeOtwTransport.resource("html_error.html")));
        OtwSession s = session(t);
        try {
            s.getJson("/voice/indial/json_list", null, CallPriority.LIST);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("returned HTML, not JSON: Date range too large"));
        }
        try {
            s.getBytes("/voice/reports/download_cdrs/2026-01-01/2026-03-01", null, CallPriority.NIGHTLY);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not a download: Date range too large"));
        }
    }

    @Test
    public void realJsonFixturesParseAndTheXhrHeaderIsSent() throws Exception {
        String ipnd = FakeOtwTransport.resource("ipnd_locations_sample.json");
        FakeOtwTransport t = new FakeOtwTransport().loginOk().on("GET", "/voice/ipnd/json_locations", FakeOtwTransport.json(ipnd));
        JsonNode n = session(t).getJson("/voice/ipnd/json_locations", OtwDataTables.simple(0, 50, ""), CallPriority.LIST);
        assertTrue(n.isArray() && n.size() > 1);
        assertEquals(101897, n.get(0).get("ipnd_location_id").asInt());
        assertEquals("XMLHttpRequest", t.last("GET", "/voice/ipnd/json_locations").headers.get("X-Requested-With"));
    }

    @Test
    public void routingPathsGetAcceptJsonAndNoXhr() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk().on("GET", "/voice/routing/lists", FakeOtwTransport.json("[]"));
        session(t).getJson("/voice/routing/lists", null, CallPriority.LIST);
        FakeOtwTransport.Seen s = t.last("GET", "/voice/routing/lists");
        assertEquals("application/json", s.headers.get("Accept"));
        assertNull(s.headers.get("X-Requested-With"));
    }

    @Test
    public void csvDownloadsAreInflatedByMagicBytesAndMatchTheFixture() throws Exception {
        byte[] plain = FakeOtwTransport.bytes("cdrs_sample.csv");
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        try (GZIPOutputStream o = new GZIPOutputStream(gz)) {
            o.write(plain);
        }
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/billing/invoice_cdrs/860064", new OtwTransport.Response(200, "/x", "text/csv", gz.toByteArray()))
                .on("GET", "/voice/billing/download_uninvoiced_cdrs", new OtwTransport.Response(200, "/x", "text/csv", plain));
        OtwSession s = session(t);
        byte[] a = s.getBytes("/voice/billing/invoice_cdrs/860064", null, CallPriority.NIGHTLY);
        byte[] b = s.getBytes("/voice/billing/download_uninvoiced_cdrs", null, CallPriority.NIGHTLY);
        assertEquals(new String(plain, StandardCharsets.UTF_8), new String(a, StandardCharsets.UTF_8));
        assertEquals(new String(plain, StandardCharsets.UTF_8), new String(b, StandardCharsets.UTF_8));
        assertTrue(new String(a, StandardCharsets.UTF_8).startsWith("Call ID,Date Time,Source,Destination,Duration,State,Direction,Rateplan,Price,InvoiceNumber,SipAuthUser,DivertReason"));
    }

    @Test
    public void passwordFieldsAreMaskedInRequestLogs() {
        String masked = OtwForms.mask(java.util.Arrays.asList(new String[] {"username", "u"}, new String[] {"password", "s3cret-pw"},
                new String[] {"sip_user_password", "NEW-pass-2"}));
        assertEquals("username=u&password=***&sip_user_password=***", masked);
    }
}
