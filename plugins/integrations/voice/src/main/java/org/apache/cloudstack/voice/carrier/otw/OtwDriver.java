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

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.inject.Inject;

import org.apache.cloudstack.voice.carrier.Capability;
import org.apache.cloudstack.voice.carrier.CarrierCdr;
import org.apache.cloudstack.voice.carrier.CarrierDidDetail;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierOrdering;
import org.apache.cloudstack.voice.carrier.CarrierPorting;
import org.apache.cloudstack.voice.carrier.CarrierTeams;
import org.apache.cloudstack.voice.carrier.CarrierTrunk;
import org.apache.cloudstack.voice.carrier.TestResult;
import org.apache.cloudstack.voice.carrier.TrunkChange;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.carrier.VoiceProvider;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.Destination;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.component.AdapterBase;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The OTW carrier (DESIGN 2.1) and the write primitives that carry the portal's pitfalls (DESIGN 2.2). The facets belong to the lanes and are
 * wired through {@link OtwFacetFactories}; the static methods here are the shared, unit-tested rules every facet uses:
 * <ul>
 * <li>every parser drops any field whose name contains {@code password}; only add, rotate and reveal return a password, in memory;</li>
 * <li>a DID write re-sends the current IPND location, because the edit form posts it blank (JS fills it in) and a blank wipes the emergency address;</li>
 * <li>a password rotation posts the radio option from the same page load that offered it;</li>
 * <li>assigning DIDs to a dialplan replaces their other destinations and needs an explicit acknowledgement;</li>
 * <li>subnets and IP authentication are CIDR; a bare IP becomes {@code /32} and anything else is refused before it is sent.</li>
 * </ul>
 */
public class OtwDriver extends AdapterBase implements VoiceCarrierDriver {
    public static final String SIP_DOMAIN = "sip.netsip.net.au";
    private static final Pattern IPV4_CIDR = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?:/(\\d{1,2}))?$");
    private static final Pattern DEST_FIELD = Pattern.compile("destination\\[(\\d+)\\]\\[(\\w+)\\]");
    private static final Pattern IPND_IN_SCRIPT = Pattern.compile("/voice/ipnd/location/(\\d+)/json");

    @Inject
    private OtwSessions sessions;
    @Autowired(required = false)
    private List<OtwFacetFactories.Numbers> numbers;
    @Autowired(required = false)
    private List<OtwFacetFactories.Ordering> ordering;
    @Autowired(required = false)
    private List<OtwFacetFactories.Porting> porting;
    @Autowired(required = false)
    private List<OtwFacetFactories.Teams> teams;
    @Autowired(required = false)
    private List<OtwFacetFactories.Cdr> cdr;

    @Override
    public String type() {
        return "otw";
    }

    private static boolean has(List<?> l) {
        return l != null && !l.isEmpty();
    }

    @Override
    public Set<Capability> capabilities() {
        Set<Capability> c = EnumSet.noneOf(Capability.class);
        if (has(numbers)) {
            c.addAll(EnumSet.of(Capability.TRUNKS, Capability.DIDS, Capability.DIALPLANS, Capability.IPND, Capability.CALLFLOWS_READ));
        }
        if (has(ordering)) {
            c.addAll(EnumSet.of(Capability.ORDER_GEO, Capability.ORDER_SPECIAL, Capability.ORDER_MOBILE));
        }
        if (has(porting)) {
            c.add(Capability.PORTS_READ);
        }
        if (has(teams)) {
            c.addAll(EnumSet.of(Capability.TEAMS_DR, Capability.TEAMS_OC));
        }
        if (has(cdr)) {
            c.addAll(EnumSet.of(Capability.CDR_EXPORT, Capability.CDR_INVOICE));
        }
        return c;
    }

    private static UnsupportedOperationException unsupported(String facet) {
        return new UnsupportedOperationException("Not supported by this carrier: " + facet);
    }

    @Override
    public CarrierNumbers numbers(VoiceProvider p) {
        if (!has(numbers)) {
            throw unsupported("numbers");
        }
        return numbers.get(0).create(sessions.of(p));
    }

    @Override
    public CarrierOrdering ordering(VoiceProvider p) {
        if (!has(ordering)) {
            throw unsupported("ordering");
        }
        return ordering.get(0).create(sessions.of(p));
    }

    @Override
    public CarrierPorting porting(VoiceProvider p) {
        if (!has(porting)) {
            throw unsupported("porting");
        }
        return porting.get(0).create(sessions.of(p));
    }

    @Override
    public CarrierTeams teams(VoiceProvider p) {
        if (!has(teams)) {
            throw unsupported("teams");
        }
        return teams.get(0).create(sessions.of(p));
    }

    @Override
    public CarrierCdr cdr(VoiceProvider p) {
        if (!has(cdr)) {
            throw unsupported("cdr");
        }
        return cdr.get(0).create(sessions.of(p));
    }

    @Override
    public TestResult test(VoiceProvider p) {
        try {
            OtwSession s = sessions.of(p);
            s.reset();
            OtwSession.Whoami w = s.whoami(CallPriority.USER_READ);
            return new TestResult(true, w.viewing != null ? w.viewing : p.accountRef, w.netsipAccount, "Logged in; the session is on the expected account");
        } catch (RuntimeException e) {
            return new TestResult(false, p.accountRef, null, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- parsing (password-free)

    /** Trunks from {@code filter_json_trunks}. No password field survives: the DTO has none and the keys are never read. */
    public static List<CarrierTrunk> parseTrunks(JsonNode json) {
        List<CarrierTrunk> out = new ArrayList<>();
        JsonNode data = json.path("data");
        if (!data.isArray()) {
            return out;
        }
        for (JsonNode r : data) {
            CarrierTrunk t = new CarrierTrunk();
            t.carrierId = text(r, "id");
            t.sipUser = text(r, "sip_user_name");
            t.alias = text(r, "alias");
            t.callerId = text(r, "sip_user_cid_number");
            t.subnets = split(text(r, "sip_user_subnet"));
            t.ipAuth = split(text(r, "sip_user_ipauth"));
            String ch = text(r, "channel_limit");
            t.channelLimit = ch == null || ch.isEmpty() ? null : Integer.valueOf(ch.replaceAll("\\D", ""));
            out.add(t);
        }
        return out;
    }

    /**
     * The one place a trunk password is read out of a trunk list answer: the reveal path (D14), which asks OTW live for the single trunk and hands
     * the value to the API response. It is deliberately not part of {@link #parseTrunks}. The caller must not log or store the value.
     */
    public static String findTrunkPassword(JsonNode json, String sipUser) {
        JsonNode data = json.path("data");
        if (data.isArray()) {
            for (JsonNode r : data) {
                if (sipUser.equals(text(r, "sip_user_name"))) {
                    return text(r, "sip_user_password");
                }
            }
        }
        return null;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (s != null) {
            for (String p : s.split(",")) {
                if (!p.trim().isEmpty()) {
                    out.add(p.trim());
                }
            }
        }
        return out;
    }

    /** A bare IP becomes /32. Anything that is not an IPv4 address or CIDR is refused before anything is sent. */
    public static String cidr(String value) {
        Matcher m = IPV4_CIDR.matcher(value.trim());
        if (!m.matches()) {
            throw new IllegalArgumentException("'" + value + "' is not an IPv4 address or CIDR");
        }
        for (int i = 1; i <= 4; i++) {
            if (Integer.parseInt(m.group(i)) > 255) {
                throw new IllegalArgumentException("'" + value + "' is not an IPv4 address or CIDR");
            }
        }
        if (m.group(5) != null && Integer.parseInt(m.group(5)) > 32) {
            throw new IllegalArgumentException("'" + value + "' has a prefix length over 32");
        }
        return m.group(5) == null ? value.trim() + "/32" : value.trim();
    }

    private static String cidrList(List<String> xs) {
        List<String> out = new ArrayList<>();
        for (String x : xs) {
            out.add(cidr(x));
        }
        return String.join(",", out);
    }

    /** Form changes for a trunk add or edit. A null field is untouched; a checkbox is TRUE when on and absent when off. */
    public static Map<String, Object> trunkChanges(TrunkChange c) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (c.alias != null) {
            m.put("alias", c.alias);
        }
        if (c.callerId != null) {
            m.put("sip_user_cid_number", c.callerId);
        }
        if (c.subnets != null) {
            m.put("sip_user_subnet", cidrList(c.subnets));
        }
        if (c.ipAuth != null) {
            m.put("sip_user_ipauth", cidrList(c.ipAuth));
        }
        if (c.geoipAllow != null) {
            m.put("geoip_allow_list[]", new ArrayList<>(c.geoipAllow));
        }
        if (c.cidPrivacy != null) {
            m.put("sip_user_cid_privacy", c.cidPrivacy ? "TRUE" : null);
        }
        if (c.cidMask != null) {
            m.put("sip_user_cid_mask", c.cidMask ? "TRUE" : null);
        }
        if (c.disableSipTimers != null) {
            m.put("disable_sip_timers", c.disableSipTimers ? "TRUE" : null);
        }
        if (c.channelLimit != null) {
            m.put("channel_limit", c.channelLimit == 0 ? "" : String.valueOf(c.channelLimit));
        }
        return m;
    }

    // ---------------------------------------------------------------- destinations

    /** The OTW routing string of a destination. */
    public static String targetOf(Destination d) {
        String tcp = "TCP".equalsIgnoreCase(d.sipTransport) ? ";transport=tcp" : "";
        switch (d.type) {
            case TRUNK:
                return "SIP/" + d.target + "@" + SIP_DOMAIN + tcp;
            case SIP_URI:
                return "SIP/" + d.target + tcp;
            case PSTN:
                return "PSTN/" + d.target;
            case DIALPLAN:
                return "DIALPLAN/" + d.target;
            case CALLFLOW:
                return "CONDROUTE/" + d.target;
            case HANGUP:
                return "HANGUP/" + (d.target == null || d.target.isEmpty() ? "16" : d.target);
            case VOICEMAIL:
                return "VOICEMAIL";
            default:
                return d.target == null || d.target.isEmpty() ? "FAX2EMAIL" : "FAX2EMAIL/" + d.target;
        }
    }

    /** Parses an OTW routing string back to a destination (the reverse of {@link #targetOf}). */
    public static Destination parseTarget(String t) {
        Destination d = new Destination();
        String s = t == null ? "" : t;
        if (s.startsWith("SIP/")) {
            String rest = s.substring(4);
            if (rest.endsWith(";transport=tcp")) {
                d.sipTransport = "TCP";
                rest = rest.substring(0, rest.length() - ";transport=tcp".length());
            }
            if (rest.endsWith("@" + SIP_DOMAIN)) {
                d.type = Destination.Type.TRUNK;
                d.target = rest.substring(0, rest.length() - SIP_DOMAIN.length() - 1);
            } else {
                d.type = Destination.Type.SIP_URI;
                d.target = rest;
            }
        } else if (s.startsWith("PSTN/")) {
            d.type = Destination.Type.PSTN;
            d.target = s.substring(5);
        } else if (s.startsWith("DIALPLAN/")) {
            d.type = Destination.Type.DIALPLAN;
            d.target = s.substring(9);
        } else if (s.startsWith("CONDROUTE/")) {
            d.type = Destination.Type.CALLFLOW;
            d.target = s.substring(10);
        } else if (s.startsWith("HANGUP/")) {
            d.type = Destination.Type.HANGUP;
            d.target = s.substring(7);
        } else if (s.startsWith("FAX2EMAIL")) {
            d.type = Destination.Type.FAX;
            d.target = s.length() > 10 ? s.substring(10) : "";
        } else {
            d.type = Destination.Type.VOICEMAIL;
            d.target = "";
        }
        return d;
    }

    /** {@code destination[N][...]} pairs as {@code route_did} posts them: ids are NEW, defaults are the portal's own. */
    public static List<String[]> didDestinationPairs(List<Destination> destinations) {
        List<String[]> extra = new ArrayList<>();
        int i = 1;
        for (Destination d : destinations) {
            String target = targetOf(d);
            boolean pstn = target.startsWith("PSTN/");
            String failover = String.valueOf(d.failoverSeconds != null ? d.failoverSeconds : (pstn ? 120 : -1));
            String p = "destination[" + i + "]";
            extra.add(new String[] {p + "[id]", "NEW"});
            extra.add(new String[] {p + "[inbound_cid_override]", d.cidFormat});
            extra.add(new String[] {p + "[failover]", failover});
            extra.add(new String[] {p + "[progress_timeout]", String.valueOf(d.progressTimeout)});
            extra.add(new String[] {p + "[ruri]", d.ruri == null ? "" : d.ruri});
            extra.add(new String[] {p + "[sip_cid_type]", d.cidHeader});
            extra.add(new String[] {p + "[target]", target});
            if (target.startsWith("SIP/")) {
                extra.add(new String[] {p + "[destination_format]", d.destinationFormat});
            }
            for (String c : d.continueOnFail) {
                extra.add(new String[] {p + "[continue_on_fail][]", c});
            }
            i++;
        }
        return extra;
    }

    /** {@code dest[]} columns of a dialplan edit. */
    public static List<String[]> dialplanDestinationPairs(List<Destination> destinations) {
        List<String[]> extra = new ArrayList<>();
        for (Destination d : destinations) {
            String target = targetOf(d);
            boolean pstn = target.startsWith("PSTN/");
            extra.add(new String[] {"dest[]", "NEW"});
            extra.add(new String[] {"dest_target[]", target});
            extra.add(new String[] {"dest_failover[]", String.valueOf(d.failoverSeconds != null ? d.failoverSeconds : (pstn ? 120 : -1))});
            extra.add(new String[] {"dest_num_format[]", d.destinationFormat});
            extra.add(new String[] {"dest_sip_cid_type[]", d.cidHeader});
            extra.add(new String[] {"dest_progress_timeout[]", String.valueOf(d.progressTimeout)});
        }
        return extra;
    }

    // ---------------------------------------------------------------- DID edit page

    private static String didPagePath(String number) {
        return "/voice/indial/" + number.replace("#", "%23") + "/edit";
    }

    private static String didActionRegex(String number, String tail) {
        return "/voice/indial/(?:" + Pattern.quote(number) + "|" + Pattern.quote(number.replace("#", "%23")) + ")/" + tail + "$";
    }

    /** Alias, emergency location and the ordered destinations from a DID's edit page. The IPND id is only in the page script. */
    public static CarrierDidDetail parseDid(String number, String page) {
        OtwForms.Form form = OtwForms.find(page, didActionRegex(number, "edit"));
        Map<Integer, Destination> dests = new java.util.TreeMap<>();
        Map<Integer, String> targets = new java.util.TreeMap<>();
        Map<Integer, Map<String, String>> attrs = new java.util.TreeMap<>();
        Map<Integer, List<String>> cof = new java.util.TreeMap<>();
        for (String[] p : form.pairs()) {
            Matcher m = DEST_FIELD.matcher(p[0]);
            if (!m.find()) {
                continue;
            }
            int idx = Integer.parseInt(m.group(1));
            String key = m.group(2);
            if ("continue_on_fail".equals(key)) {
                cof.computeIfAbsent(idx, k -> new ArrayList<>()).add(p[1]);
            } else if ("target".equals(key)) {
                targets.put(idx, p[1]);
            } else {
                attrs.computeIfAbsent(idx, k -> new LinkedHashMap<>()).put(key, p[1]);
            }
        }
        for (Map.Entry<Integer, String> e : targets.entrySet()) {
            Destination d = parseTarget(e.getValue());
            Map<String, String> a = attrs.getOrDefault(e.getKey(), new LinkedHashMap<>());
            d.cidFormat = a.getOrDefault("inbound_cid_override", d.cidFormat);
            d.destinationFormat = a.getOrDefault("destination_format", d.destinationFormat);
            d.ruri = a.getOrDefault("ruri", "");
            d.cidHeader = a.getOrDefault("sip_cid_type", d.cidHeader);
            if (a.containsKey("failover") && !a.get("failover").isEmpty()) {
                d.failoverSeconds = Integer.valueOf(a.get("failover"));
            }
            if (a.containsKey("progress_timeout") && !a.get("progress_timeout").isEmpty()) {
                d.progressTimeout = Integer.parseInt(a.get("progress_timeout"));
            }
            d.continueOnFail = cof.getOrDefault(e.getKey(), new ArrayList<>());
            dests.put(e.getKey(), d);
        }
        CarrierDidDetail out = new CarrierDidDetail();
        out.number = number;
        out.alias = form.first("alias");
        Matcher loc = IPND_IN_SCRIPT.matcher(page);
        String field = form.first("ipnd_location");
        out.ipndLocation = loc.find() ? loc.group(1) : (field == null || field.isEmpty() ? null : field);
        out.destinations = new ArrayList<>(dests.values());
        return out;
    }

    /**
     * Posts a DID edit and preserves the emergency address: the form posts a blank {@code ipnd_location} (JS fills it in), so the current id is
     * re-sent unless {@code changes} already sets one on purpose. One page load serves both the read and the post.
     */
    public static OtwSession.Submitted didSubmit(OtwSession s, String number, Map<String, Object> changes, Predicate<String> drop, List<String[]> extra) {
        String page = s.page(didPagePath(number), CallPriority.USER_WRITE);
        Map<String, Object> ch = new LinkedHashMap<>(changes);
        if (!ch.containsKey("ipnd_location")) {
            String loc = parseDid(number, page).ipndLocation;
            if (loc != null) {
                ch.put("ipnd_location", loc);
            }
        }
        return s.submit(didPagePath(number), didActionRegex(number, "edit"), ch, drop, extra, page, CallPriority.USER_WRITE);
    }

    /** Replaces a DID's destinations. */
    public static OtwSession.Submitted routeDid(OtwSession s, String number, List<Destination> destinations, String alias, String ipndLocation) {
        Map<String, Object> ch = new LinkedHashMap<>();
        if (alias != null) {
            ch.put("alias", alias);
        }
        if (ipndLocation != null) {
            ch.put("ipnd_location", ipndLocation);
        }
        return didSubmit(s, number, ch, k -> k.startsWith("destination["), didDestinationPairs(destinations));
    }

    // ---------------------------------------------------------------- trunk edit pages (password coupling)

    /** The result of a trunk page post. The password is present only for an add or a rotation, and is never printed. */
    public static final class TrunkPost {
        public final OtwSession.Submitted submitted;
        private final String password;

        TrunkPost(OtwSession.Submitted submitted, String password) {
            this.submitted = submitted;
            this.password = password;
        }

        public String password() {
            return password;
        }

        @Override
        public String toString() {
            return "TrunkPost[" + submitted.finalPath + "]";
        }
    }

    /**
     * Edits a trunk. The password radio offers [current, freshly generated]; the generated one is tied to the page load that offered it, so the
     * post uses the same page's form ("Unexpected password" otherwise). Without {@code rotate} the current option is re-posted, so nothing changes.
     */
    public static TrunkPost editTrunk(OtwSession s, String sipUser, TrunkChange change, boolean rotate) {
        String path = "/voice/sip_trunks/edit/" + sipUser;
        String page = s.page(path, CallPriority.USER_WRITE);
        OtwForms.Form form = OtwForms.find(page, Pattern.quote(path) + "$");
        Map<String, Object> ch = trunkChanges(change == null ? new TrunkChange() : change);
        List<String> radios = form.radioOptions("sip_user_password");
        String chosen = null;
        if (!radios.isEmpty()) {
            chosen = rotate ? radios.get(radios.size() - 1) : radios.get(0);
            ch.put("sip_user_password", chosen);
        } else if (rotate) {
            throw new OtwException("The trunk page offers no generated password; nothing was sent");
        }
        if (change != null && change.ipAuth != null) {
            ch.put("sip_user_ipauth_confirmation", "TRUE");
        }
        OtwSession.Submitted sub = s.post(form, ch, null, null, CallPriority.USER_WRITE);
        return new TrunkPost(sub, rotate ? chosen : null);
    }

    /** Adds a trunk. The portal generates the password; it is read from the same page load that is posted and returned in memory. */
    public static TrunkPost addTrunk(OtwSession s, TrunkChange change) {
        String path = "/voice/sip_trunks/add";
        String page = s.page(path, CallPriority.USER_WRITE);
        OtwForms.Form form = OtwForms.find(page, "^/voice/sip_trunks/add$");
        String generated = form.first("sip_user_password");
        OtwSession.Submitted sub = s.post(form, trunkChanges(change), null, null, CallPriority.USER_WRITE);
        return new TrunkPost(sub, generated);
    }

    // ---------------------------------------------------------------- dialplans

    /** Points DIDs at a dialplan. The portal replaces each DID's other destinations, so the caller must say it knows. */
    public static OtwSession.Submitted assignDialplan(OtwSession s, long dialplanId, List<String> numbers, boolean replaceDestinations) {
        if (!replaceDestinations) {
            throw new IllegalArgumentException("Assigning numbers to a dialplan replaces their other destinations; replacedestinations=true is required");
        }
        String page = s.page("/voice/dialplan/" + dialplanId, CallPriority.USER_WRITE);
        OtwForms.Form form = OtwForms.find(page, "/voice/dialplan/assign_indials$");
        Set<String> seen = new LinkedHashSet<>();
        List<String[]> pairs = new ArrayList<>();
        for (String[] p : form.pairs()) {
            if ("otherIndialTable_length".equals(p[0]) || !seen.add(p[0] + "\u0000" + p[1])) {
                continue;
            }
            pairs.add(p);
        }
        for (String n : numbers) {
            pairs.add(new String[] {"assign-indial[]", n});
        }
        return s.send(form.action, pairs, CallPriority.USER_WRITE);
    }

    /** Deletes a dialplan. The modal's JS fills {@code dialplan_id}, so it is added here. */
    public static OtwSession.Submitted deleteDialplan(OtwSession s, long dialplanId) {
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("dialplan_id", String.valueOf(dialplanId));
        return s.submit("/voice/dialplan/" + dialplanId, "/voice/dialplan/delete$", ch, null, null, null, CallPriority.USER_WRITE);
    }
}
