package org.apache.cloudstack.voice.carrier.otw;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.voice.carrier.CarrierCallFlow;
import org.apache.cloudstack.voice.carrier.CarrierDialplan;
import org.apache.cloudstack.voice.carrier.CarrierDid;
import org.apache.cloudstack.voice.carrier.CarrierDidDetail;
import org.apache.cloudstack.voice.carrier.CarrierIpndLocation;
import org.apache.cloudstack.voice.carrier.CarrierTeamsProduct;
import org.apache.cloudstack.voice.carrier.CarrierTrunk;
import org.apache.cloudstack.voice.carrier.CreatedTrunk;
import org.apache.cloudstack.voice.carrier.TrunkChange;
import org.apache.cloudstack.voice.carrier.TrunkRegistration;
import org.apache.cloudstack.voice.spi.Destination;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The numbers and Teams facets over scripted portal answers: list parsers, the password paths, voicemail addresses, dialplan pages and the Teams
 * product forms. The pitfalls that live in {@code OtwDriver} itself (IPND preserved, password coupling, assign-indial) are proven in
 * {@code OtwDriverTest}; here they are checked once more through the facet where the facet adds something. The HTML and JSON are synthetic,
 * written from {@code otw_voice.py} and the endpoint contract; the lab (P3) confirms them against the live portal.
 */
public class OtwNumbersTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TRUNKS = "/voice/sip_trunks/filter_json_trunks";

    /** The scripted portal plus a record of the query strings, which the shared fake does not keep. */
    private static final class Portal implements OtwTransport {
        final FakeOtwTransport fake = new FakeOtwTransport().loginOk();
        final List<String> queries = new ArrayList<>();

        @Override
        public Response execute(Request r) throws IOException {
            StringBuilder q = new StringBuilder(r.method + " " + r.path);
            for (String[] kv : r.query) {
                q.append(' ').append(kv[0]).append('=').append(kv[1]);
            }
            queries.add(q.toString());
            return fake.execute(r);
        }

        boolean asked(String method, String path, String param) {
            for (String q : queries) {
                if (q.startsWith(method + " " + path) && q.contains(param)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static OtwNumbers numbers(Portal p) {
        OtwSession.Config c = new OtwSession.Config();
        c.username = "svc-user";
        c.password = "s3cret-pw";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        return new OtwNumbers(new OtwSession(c, p, prio -> { }));
    }

    private static OtwTeams teams(Portal p) {
        OtwSession.Config c = new OtwSession.Config();
        c.username = "svc-user";
        c.password = "s3cret-pw";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        return new OtwTeams(new OtwSession(c, p, prio -> { }));
    }

    private static String trunkJson(String... users) {
        StringBuilder b = new StringBuilder("{\"recordsTotal\":" + users.length + ",\"data\":[");
        for (int i = 0; i < users.length; i++) {
            b.append(i == 0 ? "" : ",").append("{\"id\":").append(75000 + i).append(",\"alias\":\"T").append(i).append("\",\"sip_user_name\":\"").append(users[i])
                    .append("\",\"sip_user_password\":\"PW-").append(users[i]).append("\",\"sip_user_subnet\":\"\",\"sip_user_ipauth\":\"\",\"sip_user_cid_number\":\"6186170").append(i)
                    .append("\",\"channel_limit\":\"2\"}");
        }
        return b.append("]}").toString();
    }

    // ---------------------------------------------------------------- trunks and the password paths

    @Test
    public void aTrunkListCarriesNoPasswordAndRevealIsALiveReadOfOneTrunk() {
        Portal p = new Portal();
        p.fake.on("GET", TRUNKS, FakeOtwTransport.json(trunkJson("76778", "76779")));
        OtwNumbers n = numbers(p);
        List<CarrierTrunk> list = n.listTrunks();
        assertEquals(2, list.size());
        assertFalse(list.toString().contains("PW-76778"));
        assertTrue("the list asks with the real DataTables column names", p.asked("GET", TRUNKS, "columns[2][data]=sip_user_name"));
        assertFalse("a list never searches", p.asked("GET", TRUNKS, "search[value]=76778"));

        // reveal: one more request, searched by SIP user, and the value comes back to the caller only
        assertEquals("PW-76779", n.readTrunkPassword("76779"));
        assertTrue(p.asked("GET", TRUNKS, "search[value]=76779"));
        assertEquals(2, p.fake.count("GET", TRUNKS));
        // and the trunk DTO still has no way to hold it
        for (java.lang.reflect.Field f : CarrierTrunk.class.getFields()) {
            assertFalse(f.getName().toLowerCase().contains("password"));
        }
    }

    @Test
    public void aRevealThatFindsNoPasswordFailsInsteadOfReturningNothing() {
        Portal p = new Portal();
        p.fake.on("GET", TRUNKS, FakeOtwTransport.json("{\"data\":[{\"sip_user_name\":\"1\",\"sip_user_password\":\"\"}]}"));
        try {
            numbers(p).readTrunkPassword("1");
            fail();
        } catch (OtwException e) {
            assertFalse(e.getMessage().contains("PW-"));
        }
    }

    @Test
    public void addTrunkReturnsThePasswordOfThePageItPostedAndSetsChannelsInASeparateEdit() {
        Portal p = new Portal();
        p.fake.on("GET", TRUNKS, FakeOtwTransport.json(trunkJson("76778")), FakeOtwTransport.json(trunkJson("76778", "77001")))
                .on("GET", "/voice/sip_trunks/add", FakeOtwTransport.html("/voice/sip_trunks/add", FakeOtwTransport.resource("trunk_add.html")))
                .on("POST", "/voice/sip_trunks/add", FakeOtwTransport.html("/voice/sip_trunks", "<html>saved</html>"))
                .on("GET", "/voice/sip_trunks/edit/77001", FakeOtwTransport.html("/voice/sip_trunks/edit/77001",
                        FakeOtwTransport.resource("trunk_edit.html").replace("76778", "77001")))
                .on("POST", "/voice/sip_trunks/edit/77001", FakeOtwTransport.html("/voice/sip_trunks", "<html>saved</html>"));
        TrunkChange c = new TrunkChange();
        c.alias = "Customer A";
        c.subnets = Arrays.asList("203.0.113.9");
        c.channelLimit = 6;
        CreatedTrunk created = numbers(p).addTrunk(c);
        assertEquals("77001", created.trunk.sipUser);
        assertEquals("the generated value of the add page", "GEN-pass-9", created.password());
        assertFalse(created.toString().contains("GEN-pass-9"));
        FakeOtwTransport.Seen add = p.fake.last("POST", "/voice/sip_trunks/add");
        assertEquals("a bare IP is posted as /32", "203.0.113.9/32", add.get("sip_user_subnet"));
        assertEquals("GEN-pass-9", add.get("sip_user_password"));
        assertNull("the add form has no channel field", add.get("channel_limit"));
        assertEquals("the channel limit goes in an edit of the new trunk", "6", p.fake.last("POST", "/voice/sip_trunks/edit/77001").get("channel_limit"));
        assertEquals("the edit re-posts the current password, nothing is rotated", Arrays.asList("OLD-pass-1"), p.fake.last("POST", "/voice/sip_trunks/edit/77001").all("sip_user_password"));
    }

    @Test
    public void deletingATrunkChecksItIsGone() {
        Portal p = new Portal();
        p.fake.on("GET", TRUNKS, FakeOtwTransport.json(trunkJson("76778")))
                .on("GET", "/voice/sip_trunks/edit/76778", FakeOtwTransport.html("/voice/sip_trunks/edit/76778",
                        "<html><form action=\"/voice/sip_trunks/delete\" method=\"post\"><input type=\"hidden\" name=\"csrf_token\" value=\"x\"><input type=\"hidden\" name=\"sip_user_name\" value=\"76778\"></form></html>"))
                .on("POST", "/voice/sip_trunks/delete", FakeOtwTransport.html("/voice/sip_trunks", "<html>deleted</html>"));
        try {
            numbers(p).deleteTrunk("76778");
            fail("still listed after the delete");
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("still present"));
        }
        assertEquals("76778", p.fake.last("POST", "/voice/sip_trunks/delete").get("sip_user_name"));
    }

    // ---------------------------------------------------------------- registrations

    @Test
    public void theLiveRegistrationAnswerIsAUserToContactListMap() throws Exception {
        // shape seen on the portal 30 Nov 2026 (values invented): sip user -> list of contacts
        java.time.Instant now = java.time.Instant.parse("2026-11-30T00:00:00Z");
        Map<String, TrunkRegistration> r = OtwNumbers.parseRegistrations(MAPPER.readTree(
                "{\"56291\":[{\"registration_active\":true,\"digestuser\":\"56291\",\"expires\":1795985818,\"lastreg\":1795985518,\"useragent\":\"3CXPhoneSystem 20\",\"ip_client\":\"192.0.2.1\"}],"
                        + "\"58344\":[{\"registration_active\":false,\"useragent\":\"x\"},{\"registration_active\":true,\"useragent\":\"Yeastar\"}],\"60000\":[]}"), now);
        assertTrue(r.get("56291").registered);
        assertEquals("3CXPhoneSystem 20", r.get("56291").userAgent);
        assertTrue(r.get("58344").registered);
        assertFalse(r.get("60000").registered);
    }

    @Test
    public void registrationAnswersInTheLikelyShapesParseAndAnUnknownShapeNamesKeysOnly() throws Exception {
        java.time.Instant now = java.time.Instant.parse("2026-11-30T00:00:00Z");
        Map<String, TrunkRegistration> byUser = OtwNumbers.parseRegistrations(MAPPER.readTree(
                "{\"76778\":{\"registered\":true,\"user_agent\":\"3CX v20\"},\"76779\":{\"registered\":false}}"), now);
        assertTrue(byUser.get("76778").registered);
        assertEquals("3CX v20", byUser.get("76778").userAgent);
        assertFalse(byUser.get("76779").registered);
        Map<String, TrunkRegistration> rows = OtwNumbers.parseRegistrations(MAPPER.readTree(
                "{\"data\":[{\"sip_user_name\":\"76778\",\"status\":\"Registered\",\"user_agent\":\"Yeastar PSE\"},{\"sip_user_name\":\"1\",\"status\":\"Unregistered\"}]}"), now);
        assertTrue(rows.get("76778").registered);
        assertFalse(rows.get("1").registered);
        try {
            OtwNumbers.parseRegistrations(MAPPER.readTree("{\"weird\":[1,2]}"), now);
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("weird"));
        }
    }

    // ---------------------------------------------------------------- DIDs, destinations and the voicemail address

    @Test
    public void aDidListGivesNumbersAliasAndFirstDestination() throws Exception {
        List<CarrierDid> l = OtwNumbers.parseDidList(MAPPER.readTree("{\"results\":[{\"country_code\":\"61\",\"area_code\":\"8\",\"indial_number\":\"62884915\",\"alias\":\"api\","
                + "\"first_destination\":\"SIP/76778@sip.netsip.net.au\",\"route_active\":\"Active\"}]}"));
        assertEquals("61862884915", l.get(0).number);
        assertEquals("api", l.get(0).alias);
        assertEquals("SIP/76778@sip.netsip.net.au", l.get(0).firstDestination);
    }

    @Test
    public void aDialplanAnchorInTheDidListBecomesDialplanId() throws Exception {
        String anchor = "<a href=\\\"/voice/dialplan/6552/edit\\\">DIALPLAN/Inspect Direct</a>";
        List<CarrierDid> l = OtwNumbers.parseDidList(MAPPER.readTree("{\"results\":[{\"country_code\":\"61\",\"area_code\":\"1\",\"indial_number\":\"300133363\","
                + "\"first_destination\":\"" + anchor + "\"}]}"));
        assertEquals("DIALPLAN/6552", l.get(0).firstDestination);
        assertEquals("SIP/1@x", OtwNumbers.normaliseDestination("SIP/1@x"));
        assertEquals("Some text", OtwNumbers.normaliseDestination("<b>Some</b> text"));
        assertEquals(null, OtwNumbers.normaliseDestination(null));
    }

    @Test
    public void voicemailAndFaxKeepTheirAddressesThroughReadAndWrite() {
        CarrierDidDetail d = OtwNumbers.parseDidPage("61862884915", FakeOtwTransport.resource("did_edit_voicemail.html"));
        assertEquals("1234", d.ipndLocation);
        assertEquals(Destination.Type.VOICEMAIL, d.destinations.get(0).type);
        assertEquals("boss@example.com", d.destinations.get(0).target);
        assertEquals(Destination.Type.FAX, d.destinations.get(1).type);
        assertEquals("fax@example.com", d.destinations.get(1).target);
        assertEquals(Destination.Type.DIALPLAN, d.destinations.get(2).type);
        assertEquals("6002", d.destinations.get(2).target);

        List<String[]> pairs = OtwNumbers.didPairs(d.destinations);
        List<String> targets = new ArrayList<>();
        for (String[] kv : pairs) {
            if (kv[0].endsWith("[target]")) {
                targets.add(kv[1]);
            }
        }
        assertEquals(Arrays.asList("VOICEMAIL/boss@example.com", "FAX2EMAIL/fax@example.com", "DIALPLAN/6002"), targets);
    }

    @Test
    public void routingThroughTheFacetPostsTheWholeListAndKeepsTheEmergencyLocation() {
        Portal p = new Portal();
        p.fake.on("GET", "/voice/indial/61862884915/edit", FakeOtwTransport.html("/voice/indial/61862884915/edit", FakeOtwTransport.resource("did_edit.html")))
                .on("POST", "/voice/indial/61862884915/edit", FakeOtwTransport.html("/voice/indial", "<html>saved</html>"));
        Destination vm = new Destination(Destination.Type.VOICEMAIL, "ops@example.com");
        Destination pstn = new Destination(Destination.Type.PSTN, "61412345678");
        numbers(p).routeDid("61862884915", Arrays.asList(vm, pstn), null, null);
        FakeOtwTransport.Seen post = p.fake.last("POST", "/voice/indial/61862884915/edit");
        assertEquals("IPND re-sent on every DID edit", "1234", post.get("ipnd_location"));
        assertEquals("VOICEMAIL/ops@example.com", post.get("destination[1][target]"));
        assertEquals("PSTN/61412345678", post.get("destination[2][target]"));
        assertEquals("PSTN defaults to a 120 second failover", "120", post.get("destination[2][failover]"));
        assertEquals(1, post.all("destination[1][target]").size());
    }

    @Test
    public void cancellingANumberPostsTheAcceptanceToTheCancelForm() {
        Portal p = new Portal();
        p.fake.on("GET", "/voice/indial/61862884915/edit", FakeOtwTransport.html("/voice/indial/61862884915/edit",
                "<html><form action=\"/voice/indial/61862884915/cancel\" method=\"post\"><input type=\"hidden\" name=\"csrf_token\" value=\"c1\"><input type=\"checkbox\" name=\"accept\"></form></html>"))
                .on("POST", "/voice/indial/61862884915/cancel", FakeOtwTransport.html("/voice/indial", "<html>cancelled</html>"));
        numbers(p).cancelDid("61862884915");
        assertEquals("on", p.fake.last("POST", "/voice/indial/61862884915/cancel").get("accept"));
    }

    // ---------------------------------------------------------------- dialplans

    @Test
    public void dialplanListAndEditPagesParse() {
        List<CarrierDialplan> l = OtwNumbers.parseDialplanList(FakeOtwTransport.resource("dialplan_list.html"));
        assertEquals(2, l.size());
        assertEquals(6002, l.get(0).carrierId);
        assertEquals("TEST", l.get(0).name);
        assertEquals("Reception & Sales", l.get(1).name);
        assertEquals("Inactive", l.get(1).status);

        OtwNumbers.Dialplan d = OtwNumbers.parseDialplan(6002, FakeOtwTransport.resource("dialplan_edit.html"));
        assertEquals("TEST", d.name);
        assertEquals("active", d.status);
        assertEquals(2, d.destinations.size());
        assertEquals(Destination.Type.TRUNK, d.destinations.get(0).type);
        assertEquals("76778", d.destinations.get(0).target);
        assertEquals("boss@example.com", d.destinations.get(1).target);
        assertFalse(OtwNumbers.hasUnsupportedTargets(d.rawTargets));
    }

    @Test
    public void aDialplanWithRingallIsFlaggedBecauseTheEditorCouldNotWriteItBack() {
        OtwNumbers.Dialplan d = OtwNumbers.parseDialplan(6002, FakeOtwTransport.resource("dialplan_edit_ringall.html"));
        assertTrue(OtwNumbers.hasUnsupportedTargets(d.rawTargets));
    }

    @Test
    public void editingADialplanPostsColumnsWithTheVoicemailAddress() {
        Portal p = new Portal();
        p.fake.on("GET", "/voice/dialplan/6002/edit", FakeOtwTransport.html("/voice/dialplan/6002/edit", FakeOtwTransport.resource("dialplan_edit.html")))
                .on("POST", "/voice/dialplan/6002/edit", FakeOtwTransport.html("/voice/dialplan/list", "<html>saved</html>"))
                .on("GET", "/voice/indial/json_first_destination_filter", FakeOtwTransport.json("{\"results\":[]}"));
        Destination vm = new Destination(Destination.Type.VOICEMAIL, "team@example.com");
        Destination sip = new Destination(Destination.Type.TRUNK, "76778");
        numbers(p).editDialplan(6002, "Renamed", Boolean.FALSE, Arrays.asList(sip, vm));
        FakeOtwTransport.Seen post = p.fake.last("POST", "/voice/dialplan/6002/edit");
        assertEquals("Renamed", post.get("name"));
        assertEquals("inactive", post.get("status"));
        assertEquals(Arrays.asList("SIP/76778@sip.netsip.net.au", "VOICEMAIL/team@example.com"), post.all("dest_target[]"));
        assertEquals("the page's old destination columns are replaced, not appended", 2, post.all("dest[]").size());
        assertEquals("the token of the same page", "d2b2", post.get("csrf_token"));
    }

    @Test
    public void callFlowsAndEmergencyLocationsParse() throws Exception {
        CarrierCallFlow f = OtwNumbers.parseCallFlow("5236", MAPPER.readTree("{\"id\":5236,\"name\":\"Damians Test In Dial\",\"activeConfigurationVersionId\":77,\"assignedNumbers\":[\"61862884915\"]}"));
        assertEquals("Damians Test In Dial", f.name);
        assertEquals("77", f.activeVersion);
        assertEquals(Arrays.asList("61862884915"), f.assignedNumbers);
        // the live list is {count, results}; the saved fixture is the bare results array: both parse
        List<CarrierIpndLocation> a = OtwNumbers.parseIpnd(MAPPER.readTree(FakeOtwTransport.resource("ipnd_locations_sample.json")));
        List<CarrierIpndLocation> b = OtwNumbers.parseIpnd(MAPPER.readTree("{\"count\":3,\"results\":" + FakeOtwTransport.resource("ipnd_locations_sample.json") + "}"));
        assertEquals(3, a.size());
        assertEquals(a.size(), b.size());
        assertEquals("101897", a.get(0).carrierId);
        assertEquals("Austin Technology SUBIACO, WA", a.get(0).name);
    }

    // ---------------------------------------------------------------- Teams

    @Test
    public void teamsListsParseIntoProducts() throws Exception {
        List<CarrierTeamsProduct> dr = OtwTeams.parseDr(MAPPER.readTree("{\"results\":[{\"otw_service_id\":\"P956916P\",\"state\":\"Active\",\"channels\":4,"
                + "\"ms_teams_domain\":\"P956916P.teams.netsip.net.au\",\"netsip_sip_trunk\":{\"sip_user_name\":\"76778\"}}]}"));
        assertEquals("teams_dr", dr.get(0).type);
        assertEquals("P956916P", dr.get(0).carrierId);
        assertEquals(Integer.valueOf(4), dr.get(0).channels);
        assertEquals("76778", dr.get(0).tenant);
        List<CarrierTeamsProduct> oc = OtwTeams.parseOc(MAPPER.readTree("{\"results\":[{\"domain\":\"contoso.onmicrosoft.com\",\"tenant\":\"abc\",\"users\":3,\"state\":\"Active\"}]}"));
        assertEquals("teams_oc", oc.get(0).type);
        assertEquals("contoso.onmicrosoft.com", oc.get(0).carrierId);
    }

    @Test
    public void theChannelsFormAndTheCancelFormAreNeverMixedUp() {
        Portal p = new Portal();
        String page = FakeOtwTransport.resource("teams_dr_product.html");
        p.fake.on("GET", "/voice/ms_teams/direct_routing/P956916P", FakeOtwTransport.html("/voice/ms_teams/direct_routing/P956916P", page))
                .on("POST", "/voice/ms_teams/direct_routing/P956916P", FakeOtwTransport.html("/voice/ms_teams/direct_routing/P956916P", "<html>ok</html>"));
        teams(p).updateChannels("P956916P", 6);
        FakeOtwTransport.Seen post = p.fake.last("POST", "/voice/ms_teams/direct_routing/P956916P");
        assertEquals("6", post.get("channels"));
        assertEquals("update_channels", post.get("submit"));
        assertEquals("t1a1", post.get("csrf_token"));

        teams(p).cancelDirectRouting("P956916P");
        FakeOtwTransport.Seen cancel = p.fake.last("POST", "/voice/ms_teams/direct_routing/P956916P");
        assertEquals("cancel", cancel.get("submit"));
        assertNull("the cancel form has no channels field", cancel.get("channels"));
        assertNull(cancel.get("cname"));
    }

    @Test
    public void cancelRefusesWhenThePageHasNoCancelFormInsteadOfPickingAnother() {
        Portal p = new Portal();
        String onlyChannels = "<html><form id=\"update_channels_form\" action=\"/voice/ms_teams/direct_routing/P1\" method=\"post\"><input type=\"hidden\" name=\"csrf_token\" value=\"a\"><input name=\"channels\" value=\"1\"></form></html>";
        p.fake.on("GET", "/voice/ms_teams/direct_routing/P1", FakeOtwTransport.html("/voice/ms_teams/direct_routing/P1", onlyChannels));
        try {
            teams(p).cancelDirectRouting("P1");
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("nothing was sent"));
        }
        assertEquals(0, p.fake.count("POST", "/voice/ms_teams/direct_routing/P1"));
    }

    @Test
    public void addingDirectRoutingFindsTheNewProductByDifference() {
        Portal p = new Portal();
        p.fake.on("GET", "/voice/ms_teams/direct_routing/filter_json_list", FakeOtwTransport.json("{\"results\":[]}"),
                FakeOtwTransport.json("{\"results\":[{\"otw_service_id\":\"P2\",\"state\":\"Pre-Active\",\"channels\":2,\"ms_teams_domain\":\"P2.teams.netsip.net.au\"}]}"))
                .on("GET", "/voice/ms_teams/direct_routing/add", FakeOtwTransport.html("/voice/ms_teams/direct_routing/add",
                        "<html><form action=\"/voice/ms_teams/direct_routing/add\" method=\"post\"><input type=\"hidden\" name=\"csrf_token\" value=\"q\"><select name=\"sip_trunk\"><option value=\"76778\" selected>76778</option></select><input name=\"channels\" value=\"\"></form></html>"))
                .on("POST", "/voice/ms_teams/direct_routing/add", FakeOtwTransport.html("/voice/ms_teams", "<html>created</html>"));
        CarrierTeamsProduct created = teams(p).addDirectRouting("76778", 2);
        assertEquals("P2", created.carrierId);
        FakeOtwTransport.Seen post = p.fake.last("POST", "/voice/ms_teams/direct_routing/add");
        assertEquals("76778", post.get("sip_trunk"));
        assertEquals("2", post.get("channels"));
    }
}
