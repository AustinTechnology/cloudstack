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
package org.apache.cloudstack.siteconnection.carbon;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.cloudstack.siteconnection.SiteConnectionProviderVO;
import org.apache.cloudstack.siteconnection.SiteConnectionVO;
import org.apache.cloudstack.siteconnection.driver.Action;
import org.apache.cloudstack.siteconnection.driver.ActionResult;
import org.apache.cloudstack.siteconnection.driver.Outage;
import org.apache.cloudstack.siteconnection.driver.PlanOptions;
import org.apache.cloudstack.siteconnection.driver.RemoteService;
import org.apache.cloudstack.siteconnection.driver.SiteConnectionDriver;
import org.apache.cloudstack.siteconnection.driver.UsageDay;
import org.apache.cloudstack.siteconnection.spi.AddressCandidate;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.component.AdapterBase;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Aussie Broadband Carbon (https://api.carbon.aussiebroadband.com.au).
 * Login is username/password (POST /login) returning a bearer token; the token is
 * cached per provider and renewed on expiry or a 401.
 */
public class CarbonDriver extends AdapterBase implements SiteConnectionDriver {
    public static final String TYPE = "carbon";
    static final String DEFAULT_URL = "https://api.carbon.aussiebroadband.com.au";

    /** Tests that interrupt the service. Everything else Carbon lists is treated as read-only. */
    static final Set<String> FINAL_STATUSES = Set.of("completed", "complete", "passed", "success", "succeeded");

    public static final Set<String> DISRUPTIVE = Set.of("kick", "portreset", "dpuportreset", "ncdportreset", "ncdreset", "stabilityprofile");

    /** Carbon service fields kept as connection details (cost and billing fields are left out). */
    private static final String[] DETAIL_FIELDS = {"nbn_sla", "support_pack", "poi_name", "cvc_name", "ntd_id", "ntd_port", "c_tag",
            "copper_pair_id", "open_date", "contract", "interface_type", "zone", "btd_uni_port", "high_cos", "low_cos",
            "tc2_bandwidth", "max_tc4_bandwidth", "pending_upgrade", "fibre_upgrade_available", "ntd_upgrade_available",
            "is_closable_service", "has_managed_router", "supports_sdwan"};

    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    /** Keyed by API URL, username and password, so validation and later calls share one login (Carbon rate-limits logins). */
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    private static class Session {
        final String token;
        final long expiresAtMillis;

        Session(String token, long expiresAtMillis) {
            this.token = token;
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    static class CarbonResponse {
        final int status;
        final JsonNode body;

        CarbonResponse(int status, JsonNode body) {
            this.status = status;
            this.body = body;
        }

        boolean ok() {
            return status >= 200 && status < 300;
        }

        String message() {
            if (body != null && body.hasNonNull("message")) {
                return body.get("message").asText();
            }
            return "HTTP " + status;
        }
    }

    @Override
    public String getProviderType() {
        return TYPE;
    }

    @Override
    public String getDefaultUrl() {
        return DEFAULT_URL;
    }

    // ---------------------------------------------------------------- HTTP

    private String base(SiteConnectionProviderVO p) {
        String url = StringUtils.defaultIfBlank(p.getUrl(), DEFAULT_URL);
        return StringUtils.removeEnd(url.trim(), "/");
    }

    private Session login(SiteConnectionProviderVO p) {
        ObjectNode body = mapper.createObjectNode();
        body.put("username", p.getUsername());
        body.put("password", p.getPassword());
        CarbonResponse r = send(p, "POST", "/login", body, null);
        if (!r.ok() || r.body == null || !r.body.hasNonNull("accessToken")) {
            throw new CloudRuntimeException("Carbon login failed for provider " + p.getName() + ": " + r.message());
        }
        long expiresIn = r.body.path("expiresIn").asLong(3600);
        // Renew an hour early, or halfway for short tokens.
        long margin = Math.min(3600, expiresIn / 2);
        Session s = new Session(r.body.get("accessToken").asText(), System.currentTimeMillis() + (expiresIn - margin) * 1000L);
        sessions.put(sessionKey(p), s);
        return s;
    }

    private String sessionKey(SiteConnectionProviderVO p) {
        return base(p) + "|" + p.getUsername() + "|" + DigestUtils.sha256Hex(StringUtils.defaultString(p.getPassword()));
    }

    private String token(SiteConnectionProviderVO p) {
        Session s = sessions.get(sessionKey(p));
        if (s == null || System.currentTimeMillis() > s.expiresAtMillis) {
            s = login(p);
        }
        return s.token;
    }

    CarbonResponse call(SiteConnectionProviderVO p, String method, String path, JsonNode body) {
        CarbonResponse r = send(p, method, path, body, token(p));
        if (r.status == 401) {
            sessions.remove(sessionKey(p));
            r = send(p, method, path, body, token(p));
        }
        return r;
    }

    private CarbonResponse send(SiteConnectionProviderVO p, String method, String path, JsonNode body, String bearer) {
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base(p) + path)).timeout(Duration.ofSeconds(60))
                    .header("Accept", "application/json").header("User-Agent", "Apache-CloudStack-SiteConnections");
            if (bearer != null) {
                b.header("Authorization", "Bearer " + bearer);
            }
            if (body != null) {
                b.header("Content-Type", "application/json");
                b.method(method, HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> resp = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode json = null;
            if (StringUtils.isNotBlank(resp.body())) {
                try {
                    json = mapper.readTree(resp.body());
                } catch (IOException e) {
                    json = mapper.createObjectNode().put("message", StringUtils.abbreviate(resp.body(), 300));
                }
            }
            return new CarbonResponse(resp.statusCode(), json);
        } catch (IOException e) {
            throw new CloudRuntimeException("Carbon request " + method + " " + path + " failed: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CloudRuntimeException("Carbon request interrupted");
        }
    }

    private JsonNode require(CarbonResponse r, String what) {
        if (!r.ok()) {
            throw new CloudRuntimeException("Carbon " + what + " failed: " + r.message());
        }
        return r.body;
    }

    // ---------------------------------------------------------------- inventory

    @Override
    public void validate(SiteConnectionProviderVO provider) {
        require(call(provider, "GET", "/carbon/services?page=1&per_page=1", null), "service list");
    }

    /**
     * Address search for the nbn LocID (Voice emergency locations): {@code GET /carbon/addresses} with the JSON body {@code {address}} returns up to
     * 10 premises {@code {location_id, formatted, raw_data}}. Read only. {@code raw_data} is an object (the spec says string; both are accepted).
     */
    public List<AddressCandidate> searchAddresses(SiteConnectionProviderVO provider, String query) {
        ObjectNode body = mapper.createObjectNode();
        body.put("address", query);
        return parseAddresses(require(call(provider, "GET", "/carbon/addresses", body), "address search"), mapper);
    }

    static List<AddressCandidate> parseAddresses(JsonNode body, ObjectMapper mapper) {
        List<AddressCandidate> out = new ArrayList<>();
        JsonNode rows = body == null ? null : (body.isArray() ? body : body.path("data"));
        if (rows == null || !rows.isArray()) {
            return out;
        }
        for (JsonNode r : rows) {
            String loc = text(r, "location_id");
            if (loc == null) {
                continue;
            }
            AddressCandidate c = new AddressCandidate(loc, text(r, "formatted"), AddressCandidate.SOURCE_CARBON);
            JsonNode raw = r.get("raw_data");
            if (raw != null && raw.isTextual()) {
                try {
                    raw = mapper.readTree(raw.asText());
                } catch (IOException e) {
                    raw = null;
                }
            }
            if (raw != null && raw.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> it = raw.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    JsonNode v = e.getValue();
                    if (v != null && !v.isNull() && !v.isContainerNode() && !v.asText().trim().isEmpty()) {
                        c.parts.put(e.getKey(), v.asText().trim());
                    }
                }
            }
            out.add(c);
        }
        return out;
    }

    @Override
    public List<RemoteService> listServices(SiteConnectionProviderVO provider) {
        List<RemoteService> out = new ArrayList<>();
        int page = 1;
        while (true) {
            JsonNode body = require(call(provider, "GET", "/carbon/services?page=" + page + "&per_page=100", null), "service list");
            for (JsonNode s : body.path("data")) {
                out.add(toRemoteService(s));
            }
            int last = body.path("meta").path("last_page").asInt(1);
            if (page >= last || page >= 100) {
                break;
            }
            page++;
        }
        return out;
    }

    RemoteService toRemoteService(JsonNode s) {
        RemoteService r = new RemoteService();
        r.externalId = s.path("id").asText();
        String alias = text(s, "alias");
        r.name = alias == null ? null : StringUtils.abbreviate(alias.replace('\n', ' ').replaceAll("\\s+", " ").trim(), 500);
        r.connectionType = connectionType(text(s, "network_type"));
        r.accessType = text(s, "type");
        r.technology = text(s, "technology");
        if (r.technology == null && "nbnee".equals(r.accessType)) {
            r.technology = "Enterprise Ethernet";
        }
        r.status = text(s, "status");
        r.planName = text(s.path("plan"), "name");
        if (s.hasNonNull("tc4_download")) {
            r.speedDown = (int) Math.round(s.get("tc4_download").asDouble() / 1024.0);
            r.speedUp = s.hasNonNull("tc4_upload") ? (int) Math.round(s.get("tc4_upload").asDouble() / 1024.0) : null;
        } else if (s.hasNonNull("low_cos") || s.hasNonNull("high_cos")) {
            int sym = s.path("low_cos").asInt(0) + s.path("high_cos").asInt(0);
            r.speedDown = sym;
            r.speedUp = sym;
        }
        r.serviceIdentifier = StringUtils.defaultIfBlank(text(s, "service_identifier"), text(s, "avc_id"));
        r.locationId = text(s, "location_id");
        r.address = text(s, "address");
        for (JsonNode t : s.path("tags")) {
            String n = t.isObject() ? text(t, "name") : t.asText();
            if (StringUtils.isNotBlank(n)) {
                r.tags.add(n.trim());
            }
        }
        JsonNode network = s.path("network");
        ArrayNode ips = mapper.createArrayNode();
        for (JsonNode ip : network.path("ips")) {
            ObjectNode o = mapper.createObjectNode();
            o.put("ip", text(ip, "ip"));
            o.put("type", text(ip, "type"));
            o.put("rdns", text(ip, "rdns"));
            ips.add(o);
        }
        r.ipAddressesJson = ips.toString();
        ObjectNode details = mapper.createObjectNode();
        for (String f : DETAIL_FIELDS) {
            if (s.hasNonNull(f)) {
                details.set(f, s.get(f));
            }
        }
        if (network.isObject()) {
            ObjectNode n = ((ObjectNode) network).deepCopy();
            n.remove("ips");
            details.set("network", n);
        }
        r.detailsJson = details.toString();
        return r;
    }

    static String connectionType(String networkType) {
        if (networkType == null) {
            return "INTERNET";
        }
        switch (networkType.toLowerCase(Locale.ROOT)) {
            case "mpls":
                return "MPLS";
            case "layer2":
            case "l2":
                return "L2";
            case "internet":
                return "INTERNET";
            default:
                return networkType.toUpperCase(Locale.ROOT);
        }
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        if (v == null || v.isNull() || v.isMissingNode()) {
            return null;
        }
        String s = v.isValueNode() ? v.asText() : v.toString();
        return StringUtils.isBlank(s) ? null : s;
    }

    // ---------------------------------------------------------------- diagnostics

    @Override
    public List<Action> listActions(SiteConnectionProviderVO provider, SiteConnectionVO connection) {
        CarbonResponse r = call(provider, "GET", "/tests/" + connection.getExternalId() + "/available", null);
        if (r.status == 404) {
            return new ArrayList<>();
        }
        JsonNode body = require(r, "available tests");
        List<Action> actions = new ArrayList<>();
        for (JsonNode t : body) {
            String name = text(t, "name");
            String path = pathOf(provider, text(t, "link"));
            if (name == null || path == null) {
                continue;
            }
            String id;
            String lower = name.toLowerCase(Locale.ROOT);
            if (path.endsWith("/connection")) {
                id = lower.startsWith("kick") ? "kick" : "check";
            } else {
                id = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            }
            String description = StringUtils.defaultIfBlank(text(t, "summary"), text(t, "description"));
            actions.add(new Action(id, name, description, DISRUPTIVE.contains(id), path));
        }
        return actions;
    }

    /** Path part of a Carbon link, only when it points at the provider's own API host. */
    String pathOf(SiteConnectionProviderVO provider, String link) {
        if (link == null) {
            return null;
        }
        URI l = URI.create(link);
        URI b = URI.create(base(provider));
        if (l.getHost() != null && !l.getHost().equalsIgnoreCase(b.getHost())) {
            return null;
        }
        return l.getPath();
    }

    @Override
    public ActionResult startAction(SiteConnectionProviderVO provider, SiteConnectionVO connection, Action action) {
        ActionResult res = new ActionResult();
        if ("check".equals(action.id)) {
            JsonNode body = require(call(provider, "GET", action.locator, null), action.name);
            boolean up = body.path("connected").asInt(0) == 1 || body.path("connected").asBoolean(false);
            res.state = "Completed";
            res.result = up ? "Connected" : "Not connected";
            res.outputJson = String.valueOf(body);
            return res;
        }
        if ("kick".equals(action.id)) {
            CarbonResponse r = call(provider, "DELETE", action.locator, null);
            require(r, action.name);
            res.state = "Completed";
            res.result = "Kicked";
            res.outputJson = r.body == null ? null : r.body.toString();
            return res;
        }
        CarbonResponse r = call(provider, "POST", action.locator, null);
        JsonNode body = require(r, action.name);
        return fromTest(body);
    }

    @Override
    public ActionResult pollAction(SiteConnectionProviderVO provider, SiteConnectionVO connection, String externalRef) {
        JsonNode body = require(call(provider, "GET", "/tests/" + connection.getExternalId() + "/" + externalRef, null), "test result");
        return fromTest(body);
    }

    ActionResult fromTest(JsonNode t) {
        ActionResult res = new ActionResult();
        res.externalRef = text(t, "id");
        String status = StringUtils.defaultString(text(t, "status"));
        String lower = status.toLowerCase(Locale.ROOT).replace(" ", "");
        // Carbon queues tests (WaitingToBeQueued, Queued, InProgress...); a test is only finished once completed_at is set
        // or it reports a final status.
        boolean finished = t.hasNonNull("completed_at") || FINAL_STATUSES.contains(lower);
        if (lower.contains("fail") || lower.contains("error") || lower.contains("cancel")) {
            res.state = "Failed";
        } else if (finished) {
            res.state = "Completed";
        } else {
            res.state = "Running";
        }
        res.result = StringUtils.defaultIfBlank(text(t, "result"), status);
        res.outputJson = t.toString();
        return res;
    }

    // ---------------------------------------------------------------- monitoring

    /** Carbon answers connected: 0 for working NBN Enterprise Ethernet services, so their session check is ignored. */
    @Override
    public boolean supportsSessionCheck(SiteConnectionVO connection) {
        return !"nbnee".equalsIgnoreCase(connection.getAccessType());
    }

    @Override
    public Boolean checkSession(SiteConnectionProviderVO provider, SiteConnectionVO connection) {
        CarbonResponse r = call(provider, "GET", "/broadband/" + connection.getExternalId() + "/connection", null);
        if (r.status == 429 || r.status >= 500) {
            throw new CloudRuntimeException("Carbon session check: HTTP " + r.status);
        }
        if (!r.ok() || r.body == null || !r.body.has("connected")) {
            return null;
        }
        JsonNode c = r.body.get("connected");
        return c.isBoolean() ? c.asBoolean() : c.asInt(0) == 1;
    }

    @Override
    public List<Outage> listOutages(SiteConnectionProviderVO provider, SiteConnectionVO connection) {
        JsonNode body = require(call(provider, "GET", "/service/" + connection.getExternalId() + "/outages", null), "outages");
        List<Outage> out = new ArrayList<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = body.fields(); it.hasNext();) {
            Map.Entry<String, JsonNode> e = it.next();
            String group = e.getKey();
            String g = group.toLowerCase(Locale.ROOT);
            if (g.startsWith("resolved") || !e.getValue().isArray()) {
                continue;
            }
            String kind = g.startsWith("scheduled") ? "Scheduled" : g.startsWith("current") ? "Current"
                    : g.startsWith("aussie") ? "Carrier" : "NetworkEvent";
            for (JsonNode o : e.getValue()) {
                Outage x = outage(group, kind, o);
                // Aussie Broadband publishes its own planned works as network events titled "Network Maintenance"
                if ("NetworkEvent".equals(kind) && (StringUtils.containsIgnoreCase(x.title, "maint") || StringUtils.containsIgnoreCase(x.summary, "maintenance"))) {
                    x.kind = "Scheduled";
                }
                out.add(x);
            }
        }
        return out;
    }

    Outage outage(String group, String kind, JsonNode o) {
        Outage x = new Outage();
        x.kind = kind;
        x.title = first(o, "title", "reference", "summary", "type");
        if (x.title == null) {
            x.title = "Scheduled".equals(kind) ? "Scheduled NBN maintenance" : "Outage";
        }
        x.summary = first(o, "summary", "comments", "description", "reason", "impact");
        x.status = first(o, "status", "state");
        x.start = parseTime(first(o, "start_date", "start_time", "startDate", "start", "created"));
        x.end = parseTime(first(o, "end_date", "end_time", "endDate", "end", "restored_at"));
        if (x.end == null && x.start != null && o.hasNonNull("duration")) {
            x.end = new Date(x.start.getTime() + o.get("duration").asLong() * 60_000L);
        }
        String id = first(o, "id", "reference", "ticket", "outage_id");
        x.key = group + ":" + (id != null ? id : DigestUtils.sha1Hex(String.valueOf(x.title) + "|" + (x.start == null ? "" : x.start.getTime())));
        return x;
    }

    private static String first(JsonNode o, String... fields) {
        for (String f : fields) {
            String v = text(o, f);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    /** Carbon writes ISO times with a zone, or local "yyyy-MM-dd HH:mm:ss" which is taken as Melbourne time (Aussie Broadband's). */
    static Date parseTime(String s) {
        if (StringUtils.isBlank(s)) {
            return null;
        }
        try {
            return Date.from(java.time.OffsetDateTime.parse(s).toInstant());
        } catch (java.time.format.DateTimeParseException e) {
            // fall through
        }
        try {
            return Date.from(java.time.Instant.parse(s));
        } catch (java.time.format.DateTimeParseException e) {
            // fall through
        }
        try {
            String v = s.length() == 10 ? s + " 00:00:00" : s.replace('T', ' ');
            java.time.LocalDateTime l = java.time.LocalDateTime.parse(v.substring(0, Math.min(19, v.length())),
                    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            return Date.from(l.atZone(java.time.ZoneId.of("Australia/Melbourne")).toInstant());
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public List<UsageDay> listUsage(SiteConnectionProviderVO provider, SiteConnectionVO connection, Date dayInMonth) {
        java.time.LocalDate d = dayInMonth.toInstant().atZone(java.time.ZoneId.of("Australia/Perth")).toLocalDate();
        java.time.LocalDate now = java.time.LocalDate.now(java.time.ZoneId.of("Australia/Perth"));
        String path = d.getYear() == now.getYear() && d.getMonthValue() == now.getMonthValue()
                ? "/broadband/" + connection.getExternalId() + "/usage/current"
                : String.format("/broadband/%s/usage/%d/%02d", connection.getExternalId(), d.getYear(), d.getMonthValue());
        CarbonResponse r = call(provider, "GET", path, null);
        List<UsageDay> out = new ArrayList<>();
        if (!r.ok() || r.body == null) {
            return out;
        }
        for (JsonNode u : r.body.path("data")) {
            String day = text(u, "date");
            if (day == null) {
                continue;
            }
            UsageDay x = new UsageDay();
            x.day = Date.from(java.time.LocalDate.parse(day.substring(0, 10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant());
            // Carbon reports usage in megabytes
            x.download = u.hasNonNull("download") ? u.get("download").asLong() * 1_000_000L : null;
            x.upload = u.hasNonNull("upload") ? u.get("upload").asLong() * 1_000_000L : null;
            out.add(x);
        }
        return out;
    }

    @Override
    public Map<String, Double> metrics(String actionId, String outputJson) {
        Map<String, Double> m = new java.util.LinkedHashMap<>();
        if (!"linestate".equals(actionId) || StringUtils.isBlank(outputJson)) {
            return m;
        }
        try {
            JsonNode o = mapper.readTree(outputJson).path("output");
            pair(m, o, "currentSyncRate", "sync");
            pair(m, o, "attainableRate", "attainable");
            pair(m, o, "noiseMarginAverage", "snr");
            pair(m, o, "attenuationAverage", "attenuation");
            pair(m, o, "loopAttenuationAverage", "loop_attenuation");
            Double dist = number(o.get("estimatedDistanceToNodeMeters"));
            if (dist != null) {
                m.put("distance_m", dist);
            }
            String op = text(o, "operationalStatus");
            if (op != null) {
                m.put("line_up", op.toLowerCase(Locale.ROOT).contains("up") ? 1.0 : 0.0);
            }
        } catch (IOException e) {
            // no metrics from unreadable output
        }
        return m;
    }

    private static void pair(Map<String, Double> m, JsonNode o, String field, String name) {
        JsonNode n = o.path(field);
        Double down = number(n.get("downstream"));
        Double up = number(n.get("upstream"));
        if (down != null) {
            m.put(name + "_down", down);
        }
        if (up != null) {
            m.put(name + "_up", up);
        }
    }

    private static Double number(JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        if (n.isNumber()) {
            return n.asDouble();
        }
        String s = n.asText().replaceAll("[^0-9.\\-]", "");
        try {
            return s.isEmpty() ? null : Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- plans

    @Override
    public PlanOptions listPlans(SiteConnectionProviderVO provider, SiteConnectionVO connection) {
        PlanOptions o = new PlanOptions();
        o.note = "Technology upgrades (for example FTTN to Fibre) need NTD and appointment details and are ordered in Carbon.";
        if (!"nbn".equals(connection.getAccessType())) {
            o.unavailableReason = "Carbon only allows speed changes on NBN services through its API. Contact Aussie Broadband for this service.";
            return o;
        }
        CarbonResponse r = call(provider, "GET", "/planchange/" + connection.getExternalId(), null);
        if (!r.ok()) {
            o.unavailableReason = r.message();
            return o;
        }
        o.current = plan(r.body.path("current"));
        for (JsonNode p : r.body.path("available")) {
            o.available.add(plan(p));
        }
        for (JsonNode p : r.body.path("pending")) {
            o.pending.add(plan(p));
        }
        return o;
    }

    PlanOptions.Plan plan(JsonNode p) {
        if (p == null || p.isMissingNode() || p.isNull()) {
            return null;
        }
        PlanOptions.Plan x = new PlanOptions.Plan();
        // pending changes come as {"date": "2026-12-20", "plan": "Wholesale NBN 500Mbps/50Mbps"}
        if (p.has("plan") && p.get("plan").isTextual()) {
            x.name = p.get("plan").asText();
            x.effective = text(p, "date");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)Mbps/(\\d+)Mbps").matcher(x.name);
            if (m.find()) {
                x.speedDown = Integer.parseInt(m.group(1));
                x.speedUp = Integer.parseInt(m.group(2));
            }
            return x;
        }
        x.ref = text(p, "slug");
        x.name = StringUtils.defaultIfBlank(text(p, "displayName"), text(p, "name"));
        x.speedDown = p.hasNonNull("download") ? p.get("download").asInt() : null;
        x.speedUp = p.hasNonNull("upload") ? p.get("upload").asInt() : null;
        x.monthlyCostCents = p.hasNonNull("costCents") ? p.get("costCents").asInt() : null;
        x.immediate = p.hasNonNull("immediate") ? p.get("immediate").asBoolean() : null;
        x.warning = text(p, "warning");
        return x;
    }

    @Override
    public String changePlan(SiteConnectionProviderVO provider, SiteConnectionVO connection, String planRef, boolean now) {
        ObjectNode body = mapper.createObjectNode();
        body.put("plan", planRef);
        body.put("now", now);
        CarbonResponse r = call(provider, "POST", "/planchange/" + connection.getExternalId(), body);
        require(r, "plan change");
        return "Carbon accepted the plan change (HTTP " + r.status + ")";
    }

    @Override
    public String cancel(SiteConnectionProviderVO provider, SiteConnectionVO connection, Date closeDate, String reason) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd");
        f.setTimeZone(TimeZone.getTimeZone("Australia/Perth"));
        ObjectNode body = mapper.createObjectNode();
        body.put("closeDate", f.format(closeDate));
        body.put("closeReason", reason);
        CarbonResponse r = call(provider, "PATCH", "/carbon/services/" + connection.getExternalId() + "/cancel", body);
        require(r, "cancellation");
        return "Carbon accepted the cancellation for " + f.format(closeDate);
    }
}
