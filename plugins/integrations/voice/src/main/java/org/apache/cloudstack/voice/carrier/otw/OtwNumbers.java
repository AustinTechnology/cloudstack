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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.voice.carrier.CarrierCallFlow;
import org.apache.cloudstack.voice.carrier.CarrierDialplan;
import org.apache.cloudstack.voice.carrier.CarrierDid;
import org.apache.cloudstack.voice.carrier.CarrierDidDetail;
import org.apache.cloudstack.voice.carrier.CarrierIpndCreate;
import org.apache.cloudstack.voice.carrier.CarrierIpndCreated;
import org.apache.cloudstack.voice.carrier.CarrierIpndDetail;
import org.apache.cloudstack.voice.carrier.CarrierIpndLocation;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierTrunk;
import org.apache.cloudstack.voice.carrier.CreatedTrunk;
import org.apache.cloudstack.voice.carrier.TrunkChange;
import org.apache.cloudstack.voice.carrier.TrunkRegistration;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.Destination;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The numbers facet of the OTW carrier (DESIGN 2.3): trunks, registrations, DIDs, routing, dialplans, IPND locations and call flows.
 * Every portal rule lives in {@link OtwDriver}'s static write primitives (IPND preserved, password coupled to its page load, CIDR, assign-indial);
 * this class adds the list and page parsers and the read-back checks. No parser here reads a password, except {@link #readTrunkPassword}, the one
 * reader of the field, which the reveal path (D14) uses and which hands the value straight to the caller.
 *
 * <p>Priorities: lists run at {@code LIST}, the registration poll at {@code REGISTRATIONS}, user reads at {@code USER_READ} and every write at
 * {@code USER_WRITE}. {@link #at} returns a view at another priority (the nightly detail refresh uses {@code NIGHTLY}).</p>
 */
public class OtwNumbers implements CarrierNumbers {
    static final String TRUNK_LIST = "/voice/sip_trunks/filter_json_trunks";
    static final String REGISTRATION = "/voice/sip_trunks/json_registration_status";
    static final String DID_LIST = "/voice/indial/json_list";
    static final String DIALPLAN_LIST = "/voice/dialplan/list";
    static final String IPND_LIST = "/voice/ipnd/json_locations";
    static final String CALLFLOW_LIST = "/voice/routing";
    static final int IPND_PAGE = 50;
    private static final Pattern DIALPLAN_ROW = Pattern.compile(
            "href=\"/voice/dialplan/(\\d+)\"[^>]*>\\s*([^<]+?)\\s*</a>\\s*</td>\\s*<td[^>]*>\\s*([^<]*?)\\s*</td>", Pattern.DOTALL);
    private static final Pattern DIALPLAN_ID_ONLY = Pattern.compile("href=\"/voice/dialplan/(\\d+)\"[^>]*>\\s*([^<]+?)\\s*<");
    private static final Pattern CALLFLOW_ID = Pattern.compile("href=\"/voice/routing/callflows/(\\d+)\"");
    /** The target prefixes a dialplan destination can carry that the destination editor understands. */
    private static final Set<String> KNOWN_PREFIXES = new LinkedHashSet<>(java.util.Arrays.asList("SIP/", "PSTN/", "DIALPLAN/", "CONDROUTE/", "HANGUP/", "VOICEMAIL", "FAX2EMAIL"));
    private static final Pattern DEST_FIELD = Pattern.compile("destination\\[(\\d+)\\]\\[target\\]");

    /** A dialplan with the targets exactly as the portal shows them, so a caller can tell whether the destination editor can write them back. */
    public static final class Dialplan extends CarrierDialplan {
        public List<String> rawTargets = new ArrayList<>();
    }

    private final OtwSession session;
    private final CallPriority listPrio;
    private final CallPriority readPrio;
    private final CallPriority regPrio;

    public OtwNumbers(OtwSession session) {
        this(session, CallPriority.LIST, CallPriority.USER_READ, CallPriority.REGISTRATIONS);
    }

    private OtwNumbers(OtwSession session, CallPriority listPrio, CallPriority readPrio, CallPriority regPrio) {
        this.session = session;
        this.listPrio = listPrio;
        this.readPrio = readPrio;
        this.regPrio = regPrio;
    }

    /** The same facet with every read at {@code prio} (writes always stay {@code USER_WRITE}). */
    public CarrierNumbers at(CallPriority prio) {
        return new OtwNumbers(session, prio, prio, prio);
    }

    // ---------------------------------------------------------------- trunks

    private List<CarrierTrunk> trunks(CallPriority prio) {
        List<CarrierTrunk> out = new ArrayList<>();
        int start = 0;
        while (true) {
            JsonNode json = session.getJson(TRUNK_LIST, OtwDataTables.params(OtwDataTables.TRUNK_COLUMNS, 1, start, 200), prio);
            List<CarrierTrunk> page = OtwDriver.parseTrunks(json);
            out.addAll(page);
            int total = json.path("recordsTotal").asInt(out.size());
            if (page.size() < 200 || out.size() >= total) {
                return out;
            }
            start += page.size();
        }
    }

    @Override
    public List<CarrierTrunk> listTrunks() {
        return trunks(listPrio);
    }

    /**
     * The poll answer is not captured in any fixture yet: the parser accepts a JSON object keyed by SIP user, or a list (optionally under
     * {@code data}/{@code results}) of rows naming the user, a registered flag or status text and a user agent. An answer in no known shape is
     * reported with its key names only, never its values, so the shape can be fixed from the lab (P3).
     */
    @Override
    public Map<String, TrunkRegistration> registrations() {
        List<String[]> form = new ArrayList<>();
        for (Map.Entry<String, String> e : session.registrationForm(regPrio).entrySet()) {
            form.add(new String[] {e.getKey(), e.getValue()});
        }
        return parseRegistrations(session.postJson(REGISTRATION, form, regPrio), Instant.now());
    }

    static Map<String, TrunkRegistration> parseRegistrations(JsonNode json, Instant now) {
        Map<String, TrunkRegistration> out = new LinkedHashMap<>();
        JsonNode rows = json;
        for (String k : new String[] {"data", "results", "registrations"}) {
            if (json.has(k)) {
                rows = json.get(k);
                break;
            }
        }
        if (rows.isArray()) {
            for (JsonNode r : rows) {
                String user = firstText(r, "sip_user_name", "sip_user", "username", "name", "user");
                if (user != null) {
                    out.put(user, registration(user, r, now));
                }
            }
        } else if (rows.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = rows.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode v = e.getValue();
                if (v.isArray() && v.size() > 0 && !v.get(0).isObject()) {
                    continue;   // not a registration list
                }
                if (v.isArray()) {
                    // live answer: sip user -> list of contacts, each {registration_active, useragent, lastreg, ...}; none = not registered
                    JsonNode pick = null;
                    for (JsonNode c : v) {
                        if (pick == null || c.path("registration_active").asBoolean(false)) {
                            pick = c;
                        }
                    }
                    out.put(e.getKey(), pick == null ? registration(e.getKey(), com.fasterxml.jackson.databind.node.BooleanNode.FALSE, now) : registration(e.getKey(), pick, now));
                } else if (v.isObject() || v.isBoolean() || v.isTextual()) {
                    out.put(e.getKey(), registration(e.getKey(), v, now));
                }
            }
        }
        if (out.isEmpty() && rows.size() > 0) {
            List<String> keys = new ArrayList<>();
            rows.fieldNames().forEachRemaining(keys::add);
            throw new OtwException("The registration answer is in an unknown shape (keys: " + keys + ")");
        }
        return out;
    }

    private static TrunkRegistration registration(String user, JsonNode r, Instant now) {
        TrunkRegistration t = new TrunkRegistration();
        t.sipUser = user;
        t.checked = now;
        if (r.isBoolean()) {
            t.registered = r.asBoolean();
        } else if (r.isTextual()) {
            t.registered = isRegisteredText(r.asText());
        } else {
            JsonNode flag = null;
            for (String k : new String[] {"registered", "is_registered", "online", "status", "state", "registration_status", "registration_active"}) {
                if (r.has(k) && !r.get(k).isNull()) {
                    flag = r.get(k);
                    break;
                }
            }
            t.registered = flag != null && (flag.isBoolean() ? flag.asBoolean() : isRegisteredText(flag.asText()));
            t.userAgent = firstText(r, "user_agent", "useragent", "ua", "agent");
        }
        return t;
    }

    private static boolean isRegisteredText(String s) {
        String v = s.trim().toLowerCase(Locale.ROOT);
        return v.equals("registered") || v.equals("true") || v.equals("1") || v.equals("online") || v.equals("ok") || v.equals("reachable");
    }

    private static String firstText(JsonNode n, String... names) {
        for (String k : names) {
            JsonNode v = n.get(k);
            if (v != null && !v.isNull() && !v.asText().isEmpty()) {
                return v.asText();
            }
        }
        return null;
    }

    @Override
    public CreatedTrunk addTrunk(TrunkChange change) {
        Set<String> before = sipUsers(trunks(CallPriority.USER_WRITE));
        Integer channels = change.channelLimit;
        TrunkChange form = copy(change);
        form.channelLimit = null;
        OtwDriver.TrunkPost post = OtwDriver.addTrunk(session, form);
        CarrierTrunk created = null;
        for (CarrierTrunk t : trunks(CallPriority.USER_WRITE)) {
            if (!before.contains(t.sipUser)) {
                created = t;
                break;
            }
        }
        if (created == null) {
            throw new OtwException("The portal accepted the new trunk but it is not in the trunk list yet; run the trunks sync and check the portal");
        }
        String password = post.password();
        if (password == null || password.isEmpty()) {
            password = readTrunkPassword(created.sipUser);
        }
        if (channels != null && channels > 0) {
            TrunkChange c = new TrunkChange();
            c.channelLimit = channels;
            OtwDriver.editTrunk(session, created.sipUser, c, false);
            created.channelLimit = channels;
        }
        return new CreatedTrunk(created, password);
    }

    private static TrunkChange copy(TrunkChange c) {
        TrunkChange o = new TrunkChange();
        o.alias = c.alias;
        o.callerId = c.callerId;
        o.subnets = c.subnets;
        o.ipAuth = c.ipAuth;
        o.geoipAllow = c.geoipAllow;
        o.cidPrivacy = c.cidPrivacy;
        o.cidMask = c.cidMask;
        o.disableSipTimers = c.disableSipTimers;
        o.channelLimit = c.channelLimit;
        return o;
    }

    private static Set<String> sipUsers(List<CarrierTrunk> l) {
        Set<String> s = new LinkedHashSet<>();
        for (CarrierTrunk t : l) {
            s.add(t.sipUser);
        }
        return s;
    }

    @Override
    public void editTrunk(String sipUser, TrunkChange change) {
        OtwDriver.editTrunk(session, sipUser, change, false);
    }

    @Override
    public String rotateTrunkPassword(String sipUser) {
        return OtwDriver.editTrunk(session, sipUser, null, true).password();
    }

    @Override
    public String readTrunkPassword(String sipUser) {
        JsonNode json = session.getJson(TRUNK_LIST, OtwDataTables.params(OtwDataTables.TRUNK_COLUMNS, 1, 0, 25, sipUser), CallPriority.USER_READ);
        String pw = OtwDriver.findTrunkPassword(json, sipUser);
        if (pw == null || pw.isEmpty()) {
            throw new OtwException("The portal returned no password for trunk " + sipUser);
        }
        return pw;
    }

    @Override
    public void deleteTrunk(String sipUser) {
        session.submit("/voice/sip_trunks/edit/" + sipUser, "/voice/sip_trunks/delete$", null, null, null, null, CallPriority.USER_WRITE);
        if (sipUsers(trunks(CallPriority.USER_WRITE)).contains(sipUser)) {
            throw new OtwException("Trunk " + sipUser + " is still present after the delete");
        }
    }

    // ---------------------------------------------------------------- DIDs

    @Override
    public List<CarrierDid> listDids() {
        JsonNode json = session.getJson(DID_LIST, OtwDataTables.simple(0, 2000, ""), listPrio);
        return parseDidList(json);
    }

    static List<CarrierDid> parseDidList(JsonNode json) {
        List<CarrierDid> out = new ArrayList<>();
        JsonNode rows = json.has("results") ? json.get("results") : json.path("data");
        for (JsonNode r : rows) {
            CarrierDid d = new CarrierDid();
            String number = text(r, "country_code", "") + text(r, "area_code", "") + text(r, "indial_number", "");
            d.number = number.isEmpty() ? firstText(r, "number", "indial") : number;
            if (d.number == null) {
                continue;
            }
            d.alias = firstText(r, "alias");
            d.status = firstText(r, "status", "route_active");
            d.firstDestination = normaliseDestination(firstText(r, "first_destination", "destination"));
            d.ipndLocationId = firstText(r, "ipnd_location_id", "ipnd_location");
            out.add(d);
        }
        return out;
    }

    private static final Pattern DEST_DIALPLAN_HREF = Pattern.compile("href=[\"']/voice/dialplan/(\\d+)");
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]*>");

    /**
     * json_list returns a dialplan destination as an anchor ({@code <a href="/voice/dialplan/6552/edit">DIALPLAN/Inspect Direct</a>}); every consumer
     * compares the stored value with {@code DIALPLAN/<id>}, so the id is taken from the href. Any other markup is reduced to its text.
     */
    static String normaliseDestination(String v) {
        if (v == null || v.indexOf('<') < 0) {
            return v;
        }
        Matcher m = DEST_DIALPLAN_HREF.matcher(v);
        if (m.find()) {
            return "DIALPLAN/" + m.group(1);
        }
        return HTML_TAG.matcher(v).replaceAll("").replace("&amp;", "&").trim();
    }

    private static String text(JsonNode n, String field, String dflt) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? dflt : v.asText();
    }

    static String didPagePath(String number) {
        return "/voice/indial/" + number.replace("#", "%23") + "/edit";
    }

    @Override
    public CarrierDidDetail getDid(String number) {
        return parseDidPage(number, session.page(didPagePath(number), readPrio));
    }

    /** The core parser plus the e-mail of Voicemail and Fax2Email destinations, which the core one drops (portal: {@code VOICEMAIL/jett@…}). */
    static CarrierDidDetail parseDidPage(String number, String page) {
        CarrierDidDetail d = OtwDriver.parseDid(number, page);
        OtwForms.Form form = OtwForms.find(page, "/voice/indial/(?:" + Pattern.quote(number) + "|" + Pattern.quote(number.replace("#", "%23")) + ")/edit$");
        Map<Integer, String> raw = new TreeMap<>();
        for (String[] p : form.pairs()) {
            Matcher m = DEST_FIELD.matcher(p[0]);
            if (m.matches()) {
                raw.put(Integer.parseInt(m.group(1)), p[1]);
            }
        }
        applyRawTargets(d.destinations, new ArrayList<>(raw.values()));
        return d;
    }

    /** Copies the address after {@code VOICEMAIL/} and {@code FAX2EMAIL/} onto the parsed destinations (same order as the page). */
    static void applyRawTargets(List<Destination> parsed, List<String> raw) {
        for (int i = 0; i < parsed.size() && i < raw.size(); i++) {
            Destination d = parsed.get(i);
            String t = raw.get(i);
            if (d.type == Destination.Type.VOICEMAIL && t.startsWith("VOICEMAIL/")) {
                d.target = t.substring("VOICEMAIL/".length());
            } else if (d.type == Destination.Type.FAX && t.startsWith("FAX2EMAIL/")) {
                d.target = t.substring("FAX2EMAIL/".length());
            }
        }
    }

    /** The routing string of a destination, with the address on Voicemail (the core one omits it). */
    static String target(Destination d) {
        if (d.type == Destination.Type.VOICEMAIL && d.target != null && !d.target.isEmpty()) {
            return "VOICEMAIL/" + d.target;
        }
        return OtwDriver.targetOf(d);
    }

    /** {@code destination[N][...]} pairs as {@code route_did} posts them, with Voicemail's address. */
    static List<String[]> didPairs(List<Destination> destinations) {
        List<String[]> pairs = OtwDriver.didDestinationPairs(destinations);
        for (int i = 0; i < destinations.size(); i++) {
            String key = "destination[" + (i + 1) + "][target]";
            for (String[] p : pairs) {
                if (p[0].equals(key)) {
                    p[1] = target(destinations.get(i));
                }
            }
        }
        return pairs;
    }

    static List<String[]> dialplanPairs(List<Destination> destinations) {
        List<String[]> pairs = OtwDriver.dialplanDestinationPairs(destinations);
        int i = 0;
        for (String[] p : pairs) {
            if (p[0].equals("dest_target[]")) {
                p[1] = target(destinations.get(i++));
            }
        }
        return pairs;
    }

    @Override
    public void routeDid(String number, List<Destination> destinations, String alias, String ipndLocation) {
        Map<String, Object> ch = new LinkedHashMap<>();
        if (alias != null) {
            ch.put("alias", alias);
        }
        if (ipndLocation != null) {
            ch.put("ipnd_location", ipndLocation);
        }
        OtwDriver.didSubmit(session, number, ch, k -> k.startsWith("destination["), didPairs(destinations));
    }

    @Override
    public void setDid(String number, String alias, String ipndLocation) {
        Map<String, Object> ch = new LinkedHashMap<>();
        if (alias != null) {
            ch.put("alias", alias);
        }
        if (ipndLocation != null) {
            ch.put("ipnd_location", ipndLocation);
        }
        OtwDriver.didSubmit(session, number, ch, null, null);
    }

    @Override
    public void cancelDid(String number) {
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("accept", "on");
        String regex = "/voice/indial/(?:" + Pattern.quote(number) + "|" + Pattern.quote(number.replace("#", "%23")) + ")/cancel$";
        session.submit(didPagePath(number), regex, ch, null, null, null, CallPriority.USER_WRITE);
    }

    // ---------------------------------------------------------------- dialplans

    @Override
    public List<CarrierDialplan> listDialplans() {
        return parseDialplanList(session.page(DIALPLAN_LIST, listPrio));
    }

    static List<CarrierDialplan> parseDialplanList(String page) {
        List<CarrierDialplan> out = new ArrayList<>();
        Matcher m = DIALPLAN_ROW.matcher(page);
        while (m.find()) {
            CarrierDialplan d = new CarrierDialplan();
            d.carrierId = Long.parseLong(m.group(1));
            d.name = OtwForms.unescape(m.group(2));
            d.status = m.group(3).isEmpty() ? null : OtwForms.unescape(m.group(3));
            out.add(d);
        }
        if (out.isEmpty()) {
            Matcher f = DIALPLAN_ID_ONLY.matcher(page);
            while (f.find()) {
                CarrierDialplan d = new CarrierDialplan();
                d.carrierId = Long.parseLong(f.group(1));
                d.name = OtwForms.unescape(f.group(2));
                out.add(d);
            }
        }
        return out;
    }

    @Override
    public CarrierDialplan getDialplan(long id) {
        String page = session.page("/voice/dialplan/" + id + "/edit", readPrio);
        Dialplan d = parseDialplan(id, page);
        JsonNode dids = session.getJson("/voice/indial/json_first_destination_filter", firstDestinationQuery(id), readPrio);
        d.dids = parseDidList(dids).stream().map(x -> x.number).collect(java.util.stream.Collectors.toList());
        return d;
    }

    static List<String[]> firstDestinationQuery(long dialplanId) {
        List<String[]> q = OtwDataTables.simple(0, 1000, "");
        q.add(new String[] {"first_destination", "DIALPLAN/" + dialplanId});
        return q;
    }

    /** The name, status and ordered destinations of a dialplan's edit form. {@link #hasUnsupportedTargets} tells whether the editor can write them back. */
    static Dialplan parseDialplan(long id, String page) {
        OtwForms.Form form = OtwForms.find(page, "/voice/dialplan/" + id + "/edit$");
        List<String> ids = new ArrayList<>();
        List<String> targets = new ArrayList<>();
        List<String> failover = new ArrayList<>();
        List<String> format = new ArrayList<>();
        List<String> cid = new ArrayList<>();
        List<String> progress = new ArrayList<>();
        for (String[] p : form.pairs()) {
            switch (p[0]) {
                case "dest[]":
                    ids.add(p[1]);
                    break;
                case "dest_target[]":
                    targets.add(p[1]);
                    break;
                case "dest_failover[]":
                    failover.add(p[1]);
                    break;
                case "dest_num_format[]":
                    format.add(p[1]);
                    break;
                case "dest_sip_cid_type[]":
                    cid.add(p[1]);
                    break;
                case "dest_progress_timeout[]":
                    progress.add(p[1]);
                    break;
                default:
                    break;
            }
        }
        Dialplan d = new Dialplan();
        d.carrierId = id;
        d.name = form.first("name");
        d.status = form.first("status");
        for (int i = 0; i < targets.size(); i++) {
            Destination dest = OtwDriver.parseTarget(targets.get(i));
            if (targets.get(i).startsWith("VOICEMAIL/")) {
                dest.target = targets.get(i).substring("VOICEMAIL/".length());
            }
            if (i < failover.size() && !failover.get(i).isEmpty()) {
                dest.failoverSeconds = Integer.valueOf(failover.get(i));
            }
            if (i < format.size() && !format.get(i).isEmpty()) {
                dest.destinationFormat = format.get(i);
            }
            if (i < cid.size() && !cid.get(i).isEmpty()) {
                dest.cidHeader = cid.get(i);
            }
            if (i < progress.size() && !progress.get(i).isEmpty()) {
                dest.progressTimeout = Integer.parseInt(progress.get(i));
            }
            d.destinations.add(dest);
        }
        d.rawTargets = targets;
        return d;
    }

    /** True when a destination uses a target the destination editor cannot write back (for example {@code RINGALL/}, {@code ANSWER/}, {@code PLAYBACK/}). */
    public static boolean hasUnsupportedTargets(List<String> rawTargets) {
        if (rawTargets == null) {
            return false;
        }
        for (String t : rawTargets) {
            boolean known = false;
            for (String p : KNOWN_PREFIXES) {
                if (t.startsWith(p)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                return true;
            }
        }
        return false;
    }

    @Override
    public CarrierDialplan createDialplan(String name) {
        Set<Long> before = new LinkedHashSet<>();
        for (CarrierDialplan d : parseDialplanList(session.page(DIALPLAN_LIST, CallPriority.USER_WRITE))) {
            before.add(d.carrierId);
        }
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("name", name);
        session.submit("/voice/dialplan/new", "^/voice/dialplan/new$", ch, null, null, null, CallPriority.USER_WRITE);
        for (CarrierDialplan d : parseDialplanList(session.page(DIALPLAN_LIST, CallPriority.USER_WRITE))) {
            if (!before.contains(d.carrierId)) {
                return d;
            }
        }
        throw new OtwException("The portal accepted the new dialplan but it is not in the list; check the portal");
    }

    @Override
    public CarrierDialplan editDialplan(long id, String name, Boolean active, List<Destination> destinations) {
        Map<String, Object> ch = new LinkedHashMap<>();
        if (name != null) {
            ch.put("name", name);
        }
        if (active != null) {
            ch.put("status", active ? "active" : "inactive");
        }
        List<String[]> extra = null;
        java.util.function.Predicate<String> drop = null;
        if (destinations != null) {
            drop = k -> k.startsWith("dest");
            extra = dialplanPairs(destinations);
        }
        session.submit("/voice/dialplan/" + id + "/edit", "/voice/dialplan/" + id + "/edit$", ch, drop, extra, null, CallPriority.USER_WRITE);
        return getDialplan(id);
    }

    @Override
    public CarrierDialplan assignDialplan(long id, List<String> numbers) {
        OtwDriver.assignDialplan(session, id, numbers, true);
        return getDialplan(id);
    }

    @Override
    public void deleteDialplan(long id) {
        OtwDriver.deleteDialplan(session, id);
    }

    // ---------------------------------------------------------------- IPND locations and call flows

    @Override
    public List<CarrierIpndLocation> listIpndLocations() {
        return listIpnd(listPrio);
    }

    private List<CarrierIpndLocation> listIpnd(CallPriority prio) {
        List<CarrierIpndLocation> out = new ArrayList<>();
        int start = 0;
        while (true) {
            JsonNode json = session.getJson(IPND_LIST, OtwDataTables.simple(start, IPND_PAGE, ""), prio);
            List<CarrierIpndLocation> page = parseIpnd(json);
            out.addAll(page);
            int total = json.path("count").asInt(out.size());
            if (page.size() < IPND_PAGE || out.size() >= total) {
                return out;
            }
            start += page.size();
        }
    }

    static List<CarrierIpndLocation> parseIpnd(JsonNode json) {
        List<CarrierIpndLocation> out = new ArrayList<>();
        JsonNode rows = json.isArray() ? json : json.path("results");
        for (JsonNode r : rows) {
            CarrierIpndLocation l = new CarrierIpndLocation();
            l.carrierId = firstText(r, "ipnd_location_id", "id");
            l.name = firstText(r, "ipnd_location_name", "text", "name");
            l.formattedAddress = firstText(r, "formatted_address");
            for (JsonNode f : r.path("missing_fields")) {
                l.missingFields.add(f.asText());
            }
            if (l.carrierId != null) {
                out.add(l);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- IPND detail, create, assign, delete (DESIGN 21.3)

    static final String IPND_STEP1 = "/voice/ipnd/add/step1";
    private static final Pattern IPND_LOCATION_PATH = Pattern.compile("/voice/ipnd/location/(\\d+)");
    /** Lab diagnostic only: when this directory exists, each create-wizard page is written there with its CSRF tokens removed (Q26 fixtures). */
    static final java.nio.file.Path CAPTURE_DIR = java.nio.file.Paths.get("/var/log/cloudstack/management/voice-capture");
    private static final Pattern HEX40 = Pattern.compile("\\b[0-9a-fA-F]{40}\\b");
    private static final Pattern CSRF_VALUE = Pattern.compile("(csrf_token[\"']?\\s*(?:value=|:\\s*)[\"'])[0-9a-fA-F]+");

    @Override
    public CarrierIpndDetail ipndDetail(String carrierId) {
        return parseIpndDetail(carrierId, session.getJson("/voice/ipnd/location/" + carrierId + "/json", null, readPrio));
    }

    static CarrierIpndDetail parseIpndDetail(String carrierId, JsonNode j) {
        JsonNode r = j.isArray() && j.size() > 0 ? j.get(0) : (j.has("data") && j.get("data").isObject() ? j.get("data") : j);
        CarrierIpndDetail d = new CarrierIpndDetail();
        d.carrierId = carrierId;
        d.name = firstText(r, "location", "ipnd_location_name");
        d.contactName = join(firstText(r, "customer_contact_name_1"), firstText(r, "customer_contact_name_2"));
        d.contactNumber = firstText(r, "customer_contact_nr");
        d.listCode = firstText(r, "list_code");
        d.usageCode = firstText(r, "usage_code");
        d.updated = firstText(r, "update_date");
        Iterator<Map.Entry<String, JsonNode>> it = r.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            String k = e.getKey();
            if (!k.startsWith("service_") || "service_address".equals(k)) {
                continue;
            }
            String v = e.getValue() == null || e.getValue().isNull() ? "" : e.getValue().asText().trim();
            String twin = firstText(r, "directory_" + k.substring("service_".length()));
            if (!v.equals(twin == null ? "" : twin.trim())) {
                d.directoryDiffers = true;
            }
            if (!v.isEmpty()) {
                d.service.put(k.substring("service_".length()), v);
            }
        }
        return d;
    }

    private static String join(String a, String b) {
        String x = a == null ? "" : a.trim();
        String y = b == null ? "" : b.trim();
        String s = (x + " " + y).trim();
        return s.isEmpty() ? null : s;
    }

    @Override
    public List<String> ipndNumbers(String carrierId) {
        List<String[]> q = OtwDataTables.simple(0, 1000, "");
        q.add(new String[] {"ipnd_id", carrierId});
        List<String> out = new ArrayList<>();
        for (CarrierDid d : parseDidList(session.getJson("/voice/ipnd/json_indials_using_emergency_location", q, readPrio))) {
            out.add(d.number);
        }
        return out;
    }

    @Override
    public List<String> ipndUploadErrors(String carrierId) {
        List<String> out = new ArrayList<>();
        JsonNode j = session.getJson("/voice/ipnd/json_ipnd_upload_errors/" + carrierId, null, readPrio);
        JsonNode rows = j.isArray() ? j : j.path("results");
        for (JsonNode r : rows) {
            String t = r.isObject() ? firstText(r, "error", "message", "description", "error_description") : r.asText();
            out.add(t == null ? r.toString() : t);
        }
        return out;
    }

    /** The step-1 form changes: the contact, then either the free-text address or the components (the mode checkboxes switched to match). */
    public static Map<String, Object> step1Changes(CarrierIpndCreate c) {
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("customer_contact_name_1", c.contactName1);
        ch.put("customer_contact_name_2", nz(c.contactName2));
        ch.put("finding_name_1", nz(c.findingName));
        ch.put("contact_phone", c.contactPhone);
        if (c.components()) {
            ch.put("address-free-text--mode", null);
            ch.put("address-overseas-mode", null);
            ch.put("address-components-mode", "on");
            ch.put("level_number", nz(c.levelNumber));
            ch.put("flat_number", nz(c.flatNumber));
            ch.put("number", nz(c.number));
            ch.put("building_name", nz(c.buildingName));
            ch.put("street", nz(c.street));
            ch.put("street_suffix", nz(c.streetSuffix));
            ch.put("street_type", nz(c.streetType));
            ch.put("locality", nz(c.locality));
            ch.put("postcode", nz(c.postcode));
            ch.put("state", nz(c.state));
        } else {
            ch.put("address-free-text--mode", "on");
            ch.put("address-components-mode", null);
            ch.put("address-overseas-mode", null);
            ch.put("raw_address", c.rawAddress.trim());
        }
        return ch;
    }

    private static String nz(String s) {
        return s == null ? "" : s.trim();
    }

    /** Field names and types of a form, for the job trace (values are never listed). */
    static String shape(OtwForms.Form f) {
        Map<String, String> seen = new LinkedHashMap<>();
        for (OtwForms.Field x : f.fields) {
            if (!"csrf_token".equals(x.name)) {
                seen.putIfAbsent(x.name, x.type);
            }
        }
        StringBuilder sb = new StringBuilder(String.valueOf(f.action)).append(" {");
        for (Map.Entry<String, String> e : seen.entrySet()) {
            sb.append(e.getKey()).append(':').append(e.getValue()).append(' ');
        }
        return sb.toString().trim() + "}";
    }

    static String normaliseAddress(String s) {
        return s == null ? "" : s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", " ").replaceAll("\\bSTREET\\b", "ST").replaceAll("\\bROAD\\b", "RD")
                .replaceAll("\\bPARADE\\b", "PDE").replaceAll("\\bLEVEL\\b", "L").replaceAll("\\bUNIT\\b", "U").trim();
    }

    private static boolean nameField(String n) {
        String l = n.toLowerCase(Locale.ROOT);
        return l.contains("name") && !l.startsWith("customer_contact") && !l.startsWith("finding") && !l.equals("building_name") && !l.contains("override");
    }

    private void capture(String step, String page) {
        try {
            if (java.nio.file.Files.isDirectory(CAPTURE_DIR)) {
                String clean = HEX40.matcher(CSRF_VALUE.matcher(page).replaceAll("$1REDACTED")).replaceAll("REDACTED");
                java.nio.file.Files.write(CAPTURE_DIR.resolve("ipnd-" + System.currentTimeMillis() + "-" + step + ".html"), clean.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (java.io.IOException | RuntimeException e) {
            // a diagnostic must never fail the write
        }
    }

    private static void note(CarrierIpndCreate c, CarrierIpndCreated out, String line) {
        out.trace.add(line);
        if (c.onStep != null) {
            c.onStep.accept(line);
        }
    }

    private static final Pattern VERIFIED = Pattern.compile("Confirm verified address:\\s*\"([^\"]+)\"");
    private static final Pattern MATCH_NOTE = Pattern.compile("may match your address\\.?\\s*(\\([^)]*\\))");

    private static String noteText(OtwSession.Submitted cur) {
        List<String> n = new ArrayList<>(cur.flash.warning);
        n.addAll(cur.flash.success);
        return n.isEmpty() ? "" : " notes=" + n;
    }

    /** The label OTW would show for the requested structure, e.g. "UNIT 1, 541 HAY STREET, SUBIACO WA 6008" (compared normalised). */
    static String wanted(CarrierIpndCreate c) {
        if (!c.components()) {
            return c.expectedAddress != null ? c.expectedAddress : c.rawAddress;
        }
        StringBuilder sb = new StringBuilder();
        String unit = c.unitType != null ? c.unitType : (nz(c.flatNumber).isEmpty() ? null : "Unit");
        if (unit != null && !nz(c.flatNumber).isEmpty()) {
            sb.append(unit).append(' ').append(c.flatNumber).append(", ");
        }
        if (!nz(c.levelNumber).isEmpty()) {
            sb.append(c.floorType == null ? "Level" : c.floorType).append(' ').append(c.levelNumber).append(", ");
        }
        if (!nz(c.buildingName).isEmpty()) {
            sb.append(c.buildingName).append(", ");
        }
        sb.append(nz(c.number).replace(" - ", "-")).append(' ').append(nz(c.street)).append(' ').append(nz(c.streetType)).append(", ")
                .append(nz(c.locality)).append(' ').append(nz(c.state)).append(' ').append(nz(c.postcode));
        return sb.toString();
    }

    /** The overrides of OTW's "Enter a Nearby Address" form that give the requested unit, floor, building name and street number. */
    static Map<String, Object> adjustChanges(CarrierIpndCreate c, OtwForms.Form adjust) {
        Map<String, Object> ch = new LinkedHashMap<>();
        boolean flat = !nz(c.flatNumber).isEmpty();
        ch.put("ipnd_building_type_override", flat ? (c.unitType != null ? c.unitType : "Unit") : "Not a Flat");
        ch.put("ipnd_flat_override", flat ? c.flatNumber.trim() : "");
        boolean floor = !nz(c.levelNumber).isEmpty();
        ch.put("ipnd_floor_type_override", floor ? (c.floorType != null ? c.floorType : "Level") : "N/A");
        ch.put("ipnd_floor_override", floor ? c.levelNumber.trim() : "");
        ch.put("ipnd_building_name_override", nz(c.buildingName));
        String num = nz(c.number).replace(" ", "");
        if (!num.isEmpty()) {
            ch.put("ipnd_building_number_override", num);
        }
        return ch;
    }

    /**
     * Step 2 ("Confirm your details", mapped live in Q26): OTW offers the verified address it matched ("Use Matched Address", a hidden
     * {@code address} G-NAF id), an "Enter a Nearby Address" form that keeps that street and overrides unit type and number, floor type and number,
     * building name and street number, and a radio list of nearby addresses (plus "None of the above", value ""). The matched address is confirmed
     * only when it is exactly the requested one; otherwise the overrides are posted. OTW silently ignores a level sent at step 1, so a level always
     * goes through the overrides.
     */
    OtwSession.Submitted step2(CarrierIpndCreate c, CarrierIpndCreated out, OtwSession.Submitted cur) {
        OtwForms.Form confirm = null;
        OtwForms.Form adjust = null;
        OtwForms.Form pick = null;
        for (OtwForms.Form x : OtwForms.parse(cur.page)) {
            if (x.action == null || !x.action.endsWith("/voice/ipnd/add/step3") || !"post".equals(x.method)) {
                continue;
            }
            boolean radio = false;
            for (OtwForms.Field f : x.fields) {
                radio |= "radio".equals(f.type);
            }
            if (x.first("ipnd_building_type_override") != null) {
                adjust = x;
            } else if (radio) {
                pick = x;
            } else if (x.first("address") != null) {
                confirm = x;
            }
        }
        if (confirm == null && adjust == null && pick == null) {
            if (cur.page.contains("name=\"raw_address\"")) {
                throw new OtwException("OTW returned the first step again " + noteText(cur) + "; nothing was created");
            }
            throw new OtwException("OTW IPND wizard step 2 at " + cur.finalPath + " has no address form" + noteText(cur));
        }
        String text = OtwForms.text(cur.page.replaceAll("(?is)<script\\b.*?</script>", ""));
        Matcher vm = VERIFIED.matcher(text);
        String verified = vm.find() ? vm.group(1).trim() : null;
        Matcher nm = MATCH_NOTE.matcher(text);
        Map<String, String> nearby = new LinkedHashMap<>();
        if (pick != null) {
            for (Map.Entry<String, String> e : OtwForms.radioLabels(cur.page, "address").entrySet()) {
                if (!e.getKey().isEmpty()) {
                    nearby.put(e.getKey(), e.getValue());
                }
            }
        }
        String want = wanted(c);
        note(c, out, "step 2 at " + cur.finalPath + ": matched=" + verified + (nm.find() ? " " + nm.group(1) : "") + "; forms: " + (confirm == null ? "" : "confirm ")
                + (adjust == null ? "" : "adjust ") + (pick == null ? "" : "nearby(" + nearby.size() + ")") + "; wanted=" + want);
        out.candidates.clear();
        if (verified != null) {
            out.candidates.put("", verified);
        }
        out.candidates.putAll(nearby);
        boolean exact = verified != null && normaliseAddress(verified).equals(normaliseAddress(want));
        if (c.addressChoice != null && nearby.containsKey(c.addressChoice)) {
            out.confirmedAddress = nearby.get(c.addressChoice);
            note(c, out, "step 2: nearby address chosen by the user: " + out.confirmedAddress);
            if (c.validateOnly) {
                return cur;
            }
            Map<String, Object> ch = new LinkedHashMap<>();
            ch.put("address", c.addressChoice);
            OtwSession.Submitted next = session.post(pick, ch, null, null, CallPriority.USER_WRITE);
            capture("step3", next.page);
            return next;
        }
        if (confirm != null && exact) {
            out.confirmedAddress = verified;
            note(c, out, "step 2: confirm the matched address (exact)");
            if (c.validateOnly) {
                return cur;
            }
            OtwSession.Submitted next = session.post(confirm, null, null, null, CallPriority.USER_WRITE);
            capture("step3", next.page);
            return next;
        }
        if (adjust != null && c.components()) {
            Map<String, Object> ch = adjustChanges(c, adjust);
            out.confirmedAddress = want;
            note(c, out, "step 2: adjust " + adjust.first("base_address") + " with " + ch);
            if (c.validateOnly) {
                return cur;
            }
            OtwSession.Submitted next = session.post(adjust, ch, null, null, CallPriority.USER_WRITE);
            capture("step3", next.page);
            return next;
        }
        StringBuilder sb = new StringBuilder("OTW matched " + (verified == null ? "no address" : "\"" + verified + "\"") + ", not \"" + want + "\"");
        if (!nearby.isEmpty()) {
            sb.append("; nearby addresses (create again with otwaddress=<value>): ");
            for (Map.Entry<String, String> e : nearby.entrySet()) {
                sb.append('[').append(e.getKey()).append("] ").append(e.getValue()).append("; ");
            }
        }
        if (c.validateOnly) {
            note(c, out, sb.toString().trim());
            return cur;
        }
        throw new OtwException(sb.toString().trim() + " Nothing was created.");
    }

    @Override
    public CarrierIpndCreated createIpnd(CarrierIpndCreate c) {
        Set<String> before = new LinkedHashSet<>();
        for (CarrierIpndLocation l : listIpnd(CallPriority.USER_WRITE)) {
            before.add(l.carrierId);
        }
        CarrierIpndCreated out = new CarrierIpndCreated();
        String page1 = session.page(IPND_STEP1, CallPriority.USER_WRITE);
        OtwForms.Form f1 = OtwForms.find(page1, "/voice/ipnd/add/step2$");
        note(c, out, "step 1 " + shape(f1) + (c.components() ? " (components)" : " (free text)"));
        OtwSession.Submitted cur = session.post(f1, step1Changes(c), null, null, CallPriority.USER_WRITE);
        capture("step2", cur.page);
        cur = step2(c, out, cur);
        if (c.validateOnly) {
            return out;
        }
        for (int step = 3; step <= 4 && cur.finalPath != null && cur.finalPath.contains("/voice/ipnd/add"); step++) {
            OtwForms.Form f = null;
            for (OtwForms.Form x : OtwForms.parse(cur.page)) {
                if (x.action != null && x.action.contains("/voice/ipnd/add") && "post".equals(x.method)) {
                    f = x;
                    break;
                }
            }
            if (f == null) {
                String why = OtwForms.pageError(cur.page);
                throw new OtwException("OTW IPND wizard step " + step + " at " + cur.finalPath + " has no form" + (why == null ? "" : " (" + why + ")") + "; nothing was named");
            }
            if (f.first("raw_address") != null || f.first("ipnd_building_type_override") != null) {
                throw new OtwException("OTW returned an address step again at " + cur.finalPath + " " + noteText(cur) + "; nothing was named");
            }
            note(c, out, "step " + step + " at " + cur.finalPath + " " + shape(f) + noteText(cur));
            Map<String, Object> ch = new LinkedHashMap<>();
            for (OtwForms.Field x : f.fields) {
                if (("text".equals(x.type) || "textarea".equals(x.type)) && nameField(x.name)) {
                    ch.put(x.name, c.locationName);
                } else if ("list_code".equals(x.name)) {
                    ch.put(x.name, c.findingName == null || c.findingName.trim().isEmpty() ? "UL" : "LE");
                } else if ("usage_code".equals(x.name)) {
                    ch.put(x.name, "B");
                } else if ("radio".equals(x.type) && f.first(x.name) == null) {
                    throw new OtwException("OTW IPND wizard step " + step + " asks an unknown question (" + x.name + ": " + OtwForms.radioLabels(cur.page, x.name).values() + ")");
                }
            }
            cur = session.post(f, ch, null, null, CallPriority.USER_WRITE);
            capture("step" + (step + 1), cur.page);
        }
        if (cur.finalPath != null && cur.finalPath.contains("/voice/ipnd/add")) {
            throw new OtwException("OTW IPND wizard did not finish (still at " + cur.finalPath + ")");
        }
        note(c, out, "finished at " + cur.finalPath + (cur.flash.success.isEmpty() ? "" : " success=" + cur.flash.success));
        Matcher m = cur.finalPath == null ? null : IPND_LOCATION_PATH.matcher(cur.finalPath);
        String fromPath = m != null && m.find() ? m.group(1) : null;
        for (CarrierIpndLocation l : listIpnd(CallPriority.USER_WRITE)) {
            if (!before.contains(l.carrierId) && (fromPath == null || fromPath.equals(l.carrierId))) {
                out.carrierId = l.carrierId;
                out.name = l.name;
                break;
            }
        }
        if (out.carrierId == null) {
            throw new OtwException("OTW accepted the new emergency location but it is not in the location list yet; run the ipnd sync and check the portal");
        }
        return out;
    }

    @Override
    public void assignIpnd(String carrierId, List<String> numbers) {
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("id", carrierId);
        ch.put("assign-indial[]", numbers);
        session.submit("/voice/ipnd/location/" + carrierId, "/voice/ipnd/assign_indials$", ch, null, null, null, CallPriority.USER_WRITE);
    }

    @Override
    public void deleteIpnd(String carrierId) {
        session.submit("/voice/ipnd/location/" + carrierId, "/voice/ipnd/delete_location/" + carrierId + "$", null, null, null, null, CallPriority.USER_WRITE);
        for (CarrierIpndLocation l : listIpnd(CallPriority.USER_WRITE)) {
            if (carrierId.equals(l.carrierId)) {
                throw new OtwException("Emergency location " + carrierId + " is still present after the delete");
            }
        }
    }

    @Override
    public List<CarrierCallFlow> listCallFlows() {
        List<CarrierCallFlow> out = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        Matcher m = CALLFLOW_ID.matcher(session.page(CALLFLOW_LIST, listPrio));
        while (m.find()) {
            ids.add(m.group(1));
        }
        for (String id : ids) {
            out.add(parseCallFlow(id, session.getJson("/voice/routing/callflows/configurations/" + id, null, listPrio)));
        }
        return out;
    }

    static CarrierCallFlow parseCallFlow(String id, JsonNode json) {
        CarrierCallFlow f = new CarrierCallFlow();
        f.carrierId = id;
        f.name = firstText(json, "name");
        f.activeVersion = firstText(json, "activeConfigurationVersionName", "activeConfigurationVersionId");
        for (JsonNode n : json.path("assignedNumbers")) {
            f.assignedNumbers.add(n.isObject() ? firstText(n, "number", "indial", "indialNumber") : n.asText());
        }
        return f;
    }
}
