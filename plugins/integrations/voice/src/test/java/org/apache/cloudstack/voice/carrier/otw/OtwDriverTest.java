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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.cloudstack.voice.carrier.CarrierDidDetail;
import org.apache.cloudstack.voice.carrier.CarrierTrunk;
import org.apache.cloudstack.voice.carrier.TrunkChange;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.Destination;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Form parsing and the write rules that carry the portal's pitfalls: IPND preservation, password-page coupling, dialplan assignment, CIDR. */
public class OtwDriverTest {
    private static final OtwSession.Budget NO_BUDGET = p -> { };

    private static OtwSession session(FakeOtwTransport t) {
        OtwSession.Config c = new OtwSession.Config();
        c.username = "svc-user";
        c.password = "s3cret-pw";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        return new OtwSession(c, t, NO_BUDGET);
    }

    private static List<String> names(FakeOtwTransport.Seen s) {
        List<String> out = new ArrayList<>();
        for (String[] p : s.form) {
            out.add(p[0] + "=" + p[1]);
        }
        return out;
    }

    // ---------------------------------------------------------------- forms

    @Test
    public void formParsingMatchesABrowser() {
        OtwForms.Form f = OtwForms.find(FakeOtwTransport.resource("trunk_edit.html"), "/voice/sip_trunks/edit/76778$");
        List<String> pairs = new ArrayList<>();
        for (String[] p : f.pairs()) {
            pairs.add(p[0] + "=" + p[1]);
        }
        // checked radio and checkbox only; the unchecked ones and the submit button are not successful controls
        assertEquals(Arrays.asList("csrf_token=feedface01", "alias=AI Test Trunk", "sip_user_cid_number=61862884915", "sip_user_subnet=203.0.113.7/32",
                "sip_user_ipauth=", "sip_user_password=OLD-pass-1", "geoip_allow_list[]=AU", "channel_limit=4"), pairs);
        assertEquals(Arrays.asList("OLD-pass-1", "NEW-pass-2"), f.radioOptions("sip_user_password"));
    }

    @Test
    public void bannersAreNotErrorsButDangerBoxesAre() {
        OtwForms.Flash banner = OtwForms.flash(FakeOtwTransport.resource("trunk_edit.html"));
        assertTrue("the 'will not be saved until' banner is static", banner.error.isEmpty() && banner.warning.isEmpty());
        OtwForms.Flash viewing = OtwForms.flash(FakeOtwTransport.resource("accounts_details.html"));
        assertTrue(viewing.warning.isEmpty() && viewing.error.isEmpty());
        assertEquals(Arrays.asList("Invalid username or password"), OtwForms.flash(FakeOtwTransport.resource("login_failed.html")).error);
    }

    @Test
    public void csrfIsFoundInAnInputOrInTheDataTablesScript() {
        assertEquals("feedface01", OtwForms.csrf(FakeOtwTransport.resource("trunk_edit.html")));
        assertEquals("deadbeef0102", OtwForms.csrf(FakeOtwTransport.resource("sip_trunks.html")));
        assertNull(OtwForms.csrf("<html></html>"));
    }

    @Test
    public void dataTablesParametersCarryTheRealColumnNames() {
        List<String[]> p = OtwDataTables.params(OtwDataTables.TRUNK_COLUMNS, 1, 0, 1000);
        List<String> flat = new ArrayList<>();
        for (String[] kv : p) {
            flat.add(kv[0] + "=" + kv[1]);
        }
        assertTrue(flat.contains("columns[0][data]=0"));
        assertTrue(flat.contains("columns[1][data]=alias"));
        assertTrue(flat.contains("columns[2][data]=sip_user_name"));
        assertTrue(flat.contains("columns[5][data]=channel_limit"));
        assertTrue(flat.contains("order[0][column]=1"));
        assertTrue(flat.contains("length=1000"));
    }

    // ---------------------------------------------------------------- trunks

    @Test
    public void trunkListDropsPasswordsAndKeepsTheRest() throws Exception {
        // modelled on the trunk list keys in OTW-API/docs/ENDPOINTS.md; the real list is not saved as a fixture because it carries passwords
        String json = "{\"data\":[{\"id\":75778,\"alias\":\"AI Test Trunk\",\"sip_user_name\":\"76778\",\"sip_user_password\":\"PLAIN-secret\","
                + "\"sip_user_subnet\":\"203.0.113.7/32,198.51.100.0/24\",\"sip_user_ipauth\":\"\",\"sip_user_cid_number\":\"61862884915\",\"channel_limit\":\"4\"}]}";
        List<CarrierTrunk> t = OtwDriver.parseTrunks(new ObjectMapper().readTree(json));
        assertEquals(1, t.size());
        assertEquals("76778", t.get(0).sipUser);
        assertEquals("75778", t.get(0).carrierId);
        assertEquals(Arrays.asList("203.0.113.7/32", "198.51.100.0/24"), t.get(0).subnets);
        assertEquals(Integer.valueOf(4), t.get(0).channelLimit);
        for (java.lang.reflect.Field f : CarrierTrunk.class.getFields()) {
            assertFalse("no password field on the DTO", f.getName().toLowerCase().contains("password"));
        }
        assertFalse(t.get(0).toString().contains("PLAIN-secret"));
        // the reveal path (D14) is the only reader of the password field, and it finds the right trunk
        assertEquals("PLAIN-secret", OtwDriver.findTrunkPassword(new ObjectMapper().readTree(json), "76778"));
        assertNull(OtwDriver.findTrunkPassword(new ObjectMapper().readTree(json), "99999"));
    }

    @Test
    public void rotatePostsTheGeneratedPasswordFromTheSamePageLoad() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/sip_trunks/edit/76778", FakeOtwTransport.html("/voice/sip_trunks/edit/76778", FakeOtwTransport.resource("trunk_edit.html")))
                .on("POST", "/voice/sip_trunks/edit/76778", FakeOtwTransport.html("/voice/sip_trunks", "<html>saved</html>"));
        OtwDriver.TrunkPost r = OtwDriver.editTrunk(session(t), "76778", new TrunkChange(), true);
        assertEquals("NEW-pass-2", r.password());
        assertEquals("one GET of the edit page, then the POST from that load", 1, t.count("GET", "/voice/sip_trunks/edit/76778"));
        FakeOtwTransport.Seen post = t.last("POST", "/voice/sip_trunks/edit/76778");
        assertEquals(Arrays.asList("NEW-pass-2"), post.all("sip_user_password"));
        assertEquals("the token of the same page", "feedface01", post.get("csrf_token"));
        assertFalse("the result never prints the password", r.toString().contains("NEW-pass-2"));
    }

    @Test
    public void anEditWithoutRotationReSendsTheCurrentPasswordAndReturnsNone() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/sip_trunks/edit/76778", FakeOtwTransport.html("/voice/sip_trunks/edit/76778", FakeOtwTransport.resource("trunk_edit.html")))
                .on("POST", "/voice/sip_trunks/edit/76778", FakeOtwTransport.html("/voice/sip_trunks", "<html>saved</html>"));
        TrunkChange c = new TrunkChange();
        c.alias = "Renamed";
        c.ipAuth = Arrays.asList("203.0.113.9");
        c.channelLimit = 0;
        OtwDriver.TrunkPost r = OtwDriver.editTrunk(session(t), "76778", c, false);
        assertNull(r.password());
        FakeOtwTransport.Seen post = t.last("POST", "/voice/sip_trunks/edit/76778");
        assertEquals(Arrays.asList("OLD-pass-1"), post.all("sip_user_password"));
        assertEquals("Renamed", post.get("alias"));
        assertEquals("a bare IP becomes /32", "203.0.113.9/32", post.get("sip_user_ipauth"));
        assertEquals("TRUE", post.get("sip_user_ipauth_confirmation"));
        assertEquals("0 clears the channel limit", "", post.get("channel_limit"));
        assertEquals("untouched fields are re-posted as the page had them", "61862884915", post.get("sip_user_cid_number"));
    }

    @Test
    public void addReadsTheGeneratedPasswordFromThePostedPage() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/sip_trunks/add", FakeOtwTransport.html("/voice/sip_trunks/add", FakeOtwTransport.resource("trunk_add.html")))
                .on("POST", "/voice/sip_trunks/add", FakeOtwTransport.html("/voice/sip_trunks", "<html>added</html>"));
        TrunkChange c = new TrunkChange();
        c.alias = "New";
        c.subnets = Arrays.asList("192.0.2.10");
        c.geoipAllow = Arrays.asList("AU");
        OtwDriver.TrunkPost r = OtwDriver.addTrunk(session(t), c);
        assertEquals("GEN-pass-9", r.password());
        FakeOtwTransport.Seen post = t.last("POST", "/voice/sip_trunks/add");
        assertEquals("192.0.2.10/32", post.get("sip_user_subnet"));
        assertEquals(Arrays.asList("AU"), post.all("geoip_allow_list[]"));
    }

    @Test
    public void malformedCidrIsRefusedBeforeAnythingIsSent() {
        assertEquals("10.0.0.0/8", OtwDriver.cidr("10.0.0.0/8"));
        for (String bad : new String[] {"10.0.0.256", "10.0.0.1/33", "not-an-ip", "10.0.0", "2001:db8::1"}) {
            try {
                OtwDriver.cidr(bad);
                fail(bad);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains(bad));
            }
        }
        TrunkChange c = new TrunkChange();
        c.subnets = Arrays.asList("10.0.0.300");
        try {
            OtwDriver.trunkChanges(c);
            fail();
        } catch (IllegalArgumentException expected) {
            // refused locally
        }
    }

    // ---------------------------------------------------------------- DIDs and the IPND location

    @Test
    public void didEditPageParsesDestinationsAndTheIpndLocationFromTheScript() {
        CarrierDidDetail d = OtwDriver.parseDid("61862884915", FakeOtwTransport.resource("did_edit.html"));
        assertEquals("OTW API test", d.alias);
        assertEquals("the select is empty; the id is only in the page script", "1234", d.ipndLocation);
        assertEquals(2, d.destinations.size());
        assertEquals(Destination.Type.TRUNK, d.destinations.get(0).type);
        assertEquals("76778", d.destinations.get(0).target);
        assertEquals(Destination.Type.PSTN, d.destinations.get(1).type);
        assertEquals("61400000000", d.destinations.get(1).target);
        assertEquals(Integer.valueOf(120), d.destinations.get(1).failoverSeconds);
        assertEquals(Arrays.asList("17", "21"), d.destinations.get(1).continueOnFail);
    }

    @Test
    public void aRoutingChangePostsTheCurrentIpndLocationSoTheEmergencyAddressIsNotWiped() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/indial/61862884915/edit", FakeOtwTransport.html("/voice/indial/61862884915/edit", FakeOtwTransport.resource("did_edit.html")))
                .on("POST", "/voice/indial/61862884915/edit", FakeOtwTransport.html("/voice/indial", "<html>saved</html>"));
        Destination dialplan = new Destination(Destination.Type.DIALPLAN, "6002");
        OtwDriver.routeDid(session(t), "61862884915", Arrays.asList(dialplan), null, null);
        FakeOtwTransport.Seen post = t.last("POST", "/voice/indial/61862884915/edit");
        assertEquals("ipnd_location=1234 is posted although the form carried it blank", "1234", post.get("ipnd_location"));
        assertEquals("OTW API test", post.get("alias"));
        List<String> flat = names(post);
        for (String s : flat) {
            assertFalse("old destinations are dropped: " + s, s.startsWith("destination[1][id]=9001") || s.startsWith("destination[2]"));
        }
        assertTrue(flat.contains("destination[1][id]=NEW"));
        assertTrue(flat.contains("destination[1][target]=DIALPLAN/6002"));
        assertTrue(flat.contains("destination[1][failover]=-1"));
        assertTrue(flat.contains("destination[1][inbound_cid_override]=E164"));
        assertTrue(flat.contains("destination[1][sip_cid_type]=pid"));
        assertTrue(flat.contains("destination[1][progress_timeout]=3"));
        assertFalse("destination_format is only sent for SIP targets", flat.contains("destination[1][destination_format]=E164"));
        assertEquals("one page load serves the read and the post", 1, t.count("GET", "/voice/indial/61862884915/edit"));
    }

    @Test
    public void anExplicitIpndLocationWins() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/indial/61862884915/edit", FakeOtwTransport.html("/voice/indial/61862884915/edit", FakeOtwTransport.resource("did_edit.html")))
                .on("POST", "/voice/indial/61862884915/edit", FakeOtwTransport.html("/voice/indial", "<html>saved</html>"));
        OtwDriver.routeDid(session(t), "61862884915", Arrays.asList(new Destination(Destination.Type.VOICEMAIL, "")), null, "777");
        assertEquals("777", t.last("POST", "/voice/indial/61862884915/edit").get("ipnd_location"));
    }

    @Test
    public void sipAndPstnDestinationsUseThePortalsDefaults() {
        Destination trunk = new Destination(Destination.Type.TRUNK, "76778");
        trunk.sipTransport = "TCP";
        Destination pstn = new Destination(Destination.Type.PSTN, "61400000000");
        pstn.continueOnFail = Arrays.asList("17");
        List<String> flat = new ArrayList<>();
        for (String[] p : OtwDriver.didDestinationPairs(Arrays.asList(trunk, pstn))) {
            flat.add(p[0] + "=" + p[1]);
        }
        assertTrue(flat.contains("destination[1][target]=SIP/76778@sip.netsip.net.au;transport=tcp"));
        assertTrue(flat.contains("destination[1][destination_format]=E164"));
        assertTrue(flat.contains("destination[1][failover]=-1"));
        assertTrue(flat.contains("destination[2][target]=PSTN/61400000000"));
        assertTrue("PSTN fails over after 120 s by default", flat.contains("destination[2][failover]=120"));
        assertTrue(flat.contains("destination[2][continue_on_fail][]=17"));
        assertEquals(Destination.Type.CALLFLOW, OtwDriver.parseTarget("CONDROUTE/5236").type);
        assertEquals("16", OtwDriver.parseTarget(OtwDriver.targetOf(new Destination(Destination.Type.HANGUP, ""))).target);
    }

    // ---------------------------------------------------------------- dialplans

    @Test
    public void assigningNumbersToADialplanNeedsAcknowledgementAndPostsAssignIndial() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/dialplan/6002", FakeOtwTransport.html("/voice/dialplan/6002", FakeOtwTransport.resource("dialplan_page.html")))
                .on("POST", "/voice/dialplan/assign_indials", FakeOtwTransport.html("/voice/dialplan/6002", "<html>ok</html>"));
        try {
            OtwDriver.assignDialplan(session(t), 6002, Arrays.asList("61862884915"), false);
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("replacedestinations=true"));
        }
        assertEquals("nothing was sent", 0, t.count("POST", "/voice/dialplan/assign_indials"));
        OtwDriver.assignDialplan(session(t), 6002, Arrays.asList("61862884915", "61861705399"), true);
        FakeOtwTransport.Seen post = t.last("POST", "/voice/dialplan/assign_indials");
        assertEquals(Arrays.asList("61862884915", "61861705399"), post.all("assign-indial[]"));
        assertEquals("duplicate hidden fields collapse", 1, post.all("dialplan_id").size());
        assertEquals("the DataTables length select is dropped", 0, post.all("otherIndialTable_length").size());
    }

    @Test
    public void deletingADialplanAddsTheIdTheModalFills() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/dialplan/6002", FakeOtwTransport.html("/voice/dialplan/6002", FakeOtwTransport.resource("dialplan_page.html")))
                .on("POST", "/voice/dialplan/delete", FakeOtwTransport.html("/voice/dialplan/list", "<html>ok</html>"));
        OtwDriver.deleteDialplan(session(t), 6002);
        assertEquals("6002", t.last("POST", "/voice/dialplan/delete").get("dialplan_id"));
    }

    @Test
    public void aWriteStopsWhenThePortalShowsADangerBox() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk()
                .on("GET", "/voice/sip_trunks/edit/76778", FakeOtwTransport.html("/voice/sip_trunks/edit/76778", FakeOtwTransport.resource("trunk_edit.html")))
                .on("POST", "/voice/sip_trunks/edit/76778", FakeOtwTransport.html("/voice/sip_trunks/edit/76778",
                        "<div class=\"alert alert-danger\">Unexpected password</div>"));
        try {
            OtwDriver.editTrunk(session(t), "76778", new TrunkChange(), true);
            fail();
        } catch (OtwException e) {
            assertEquals("Unexpected password", e.getMessage());
        }
        assertEquals(CallPriority.USER_WRITE, CallPriority.valueOf("USER_WRITE"));
    }
}
