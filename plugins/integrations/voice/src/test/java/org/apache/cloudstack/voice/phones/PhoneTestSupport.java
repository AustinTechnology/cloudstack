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
package org.apache.cloudstack.voice.phones;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.yeastar.YeastarConnection;
import org.apache.cloudstack.voice.yeastar.YeastarSession;
import org.apache.cloudstack.voice.yeastar.YeastarTransport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Test doubles for the phones lane: a stateful Yeastar PSE that speaks the phone/* API, an in-memory store, and recording job/history services. */
final class PhoneTestSupport {
    static final ObjectMapper MAPPER = new ObjectMapper();

    private PhoneTestSupport() {
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-30T02:00:00Z");

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** A PBX answering get_token and the phone, extension and compatibility endpoints, recording every write call. */
    static class FakePbx implements YeastarTransport {
        final List<Map<String, Object>> phones = new ArrayList<>();
        final Map<String, Long> extensions = new LinkedHashMap<>();
        List<String> models = List.of("SIP-T46U", "SIP-T31P");
        List<String> templates = List.of("YSDP_YealinkT4");
        List<String> methods = List.of("pnp", "dhcp", "rps", "rps_fqdn");
        final List<String> writes = new ArrayList<>();
        final List<String> allCalls = new ArrayList<>();
        final Set<String> failing = new HashSet<>();
        /** A created phone shows Registered at once (the phone was already on the network and picked the new PBX up). */
        boolean registerOnCreate;
        private long nextId = 100;

        FakePbx ext(String number, long id) {
            extensions.put(number, id);
            return this;
        }

        FakePbx phone(long id, String mac, String model, String ext, String status) {
            Map<String, Object> p = new HashMap<>();
            p.put("id", id);
            p.put("mac", mac);
            p.put("vendor", "Yealink");
            p.put("model", model);
            p.put("template_name", "YSDP_YealinkT4");
            p.put("firmware", "108.86.0.20");
            p.put("assigned_ext_num", ext == null ? "Unassigned" : ext);
            p.put("assigned_ext_name", ext == null ? "" : "Ext " + ext);
            p.put("assigned_ext_status", status);
            phones.add(p);
            return this;
        }

        YeastarSession session() {
            return new YeastarSession(new YeastarConnection("https://pbx.example.com:8088", "id", "secret", null), this, System::currentTimeMillis, ms -> { });
        }

        YeastarPhones api() {
            return new YeastarPhones(session());
        }

        long writeCount() {
            return writes.size();
        }

        boolean wrote(String endpoint) {
            return writes.stream().anyMatch(w -> w.startsWith(endpoint));
        }

        private static ObjectNode ok() {
            ObjectNode n = MAPPER.createObjectNode();
            n.put("errcode", 0);
            n.put("errmsg", "SUCCESS");
            return n;
        }

        private static ArrayNode options(List<String> values, boolean texts) {
            ArrayNode a = MAPPER.createArrayNode();
            for (String v : values) {
                ObjectNode o = a.addObject();
                o.put("text", v);
                o.put("value", texts ? "9" : v);
                if (!texts) {
                    o.put("type", v.startsWith("CP") ? "Conferencephone" : "Deskphone");
                }
            }
            return a;
        }

        /** autop_method options carry the per-phone provisioning URL, with its token, in {@code text}. */
        private ArrayNode methodOptions() {
            ArrayNode a = options(methods, false);
            for (JsonNode o : a) {
                ((ObjectNode) o).put("text", "https://pbx.example.com/api/autoprovision/SECRETTOKEN");
            }
            return a;
        }

        private ObjectNode row(Map<String, Object> p) {
            ObjectNode r = MAPPER.createObjectNode();
            p.forEach((k, v) -> {
                if (v instanceof Long) {
                    r.put(k, (Long) v);
                } else {
                    r.put(k, String.valueOf(v));
                }
            });
            return r;
        }

        private Map<String, String> query(String url) {
            Map<String, String> q = new HashMap<>();
            int i = url.indexOf('?');
            if (i >= 0) {
                for (String kv : url.substring(i + 1).split("&")) {
                    String[] p = kv.split("=", 2);
                    q.put(p[0], p.length > 1 ? URLDecoder.decode(p[1], StandardCharsets.UTF_8) : "");
                }
            }
            return q;
        }

        private String error(int code) {
            ObjectNode n = MAPPER.createObjectNode();
            n.put("errcode", code);
            n.put("errmsg", "FAILED");
            return n.toString();
        }

        private String answer(String url, String body) throws IOException {
            String path = url.substring(url.indexOf("/openapi/v1.0/") + "/openapi/v1.0/".length());
            String endpoint = path.contains("?") ? path.substring(0, path.indexOf('?')) : path;
            allCalls.add(endpoint);
            if (endpoint.equals("get_token")) {
                ObjectNode n = ok();
                n.put("access_token", "TOK");
                return n.toString();
            }
            if (failing.contains(endpoint)) {
                return error(10009);
            }
            Map<String, String> q = query(url);
            ObjectNode n = ok();
            switch (endpoint) {
                case "phone/search": {
                    String want = q.getOrDefault("search_value", "").replaceAll("[^0-9A-Fa-f]", "").toUpperCase();
                    ArrayNode a = n.putArray("data");
                    for (Map<String, Object> p : phones) {
                        if (want.isEmpty() || String.valueOf(p.get("mac")).replace(":", "").toUpperCase().contains(want)) {
                            a.add(row(p));
                        }
                    }
                    n.put("total_number", a.size());
                    if (a.size() == 0) {
                        n.putNull("data");
                    }
                    return n.toString();
                }
                case "phone/get": {
                    for (Map<String, Object> p : phones) {
                        if (String.valueOf(p.get("id")).equals(q.get("id"))) {
                            ObjectNode r = row(p);
                            r.put("provisioning_method", "rps");
                            r.put("rps_pin", "123456");
                            n.set("data", r);
                        }
                    }
                    return n.toString();
                }
                case "auto_provisioning/compatibility": {
                    String menu = q.get("menu");
                    n.set("data", "phone_model".equals(menu) ? options(models, false) : "phone_template".equals(menu) ? options(templates, true) : methodOptions());
                    return n.toString();
                }
                case "extension/list": {
                    ArrayNode a = n.putArray("data");
                    extensions.forEach((num, id) -> {
                        ObjectNode e = a.addObject();
                        e.put("id", id);
                        e.put("number", num);
                        e.put("caller_id_name", "Ext " + num);
                    });
                    n.put("total_number", a.size());
                    return n.toString();
                }
                default:
                    break;
            }
            JsonNode b = MAPPER.readTree(body);
            writes.add(endpoint + " " + body);
            switch (endpoint) {
                case "phone/batchcreate":
                    for (JsonNode ph : b.path("phone_list")) {
                        long ext = ph.path("ext_id").asLong();
                        String num = extensions.entrySet().stream().filter(e -> e.getValue() == ext).map(Map.Entry::getKey).findFirst().orElse(null);
                        phone(nextId++, ph.path("mac").asText(), b.path("model").asText(), num, registerOnCreate ? "Registered" : "Unregistered");
                    }
                    break;
                case "phone/batchdelete":
                    for (JsonNode id : b.path("batch_id_list")) {
                        phones.removeIf(p -> String.valueOf(p.get("id")).equals(id.asText()));
                    }
                    break;
                case "phone/batchupdate":
                    for (JsonNode ph : b.path("phone_list")) {
                        long ext = ph.path("ext_id").asLong();
                        String num = extensions.entrySet().stream().filter(e -> e.getValue() == ext).map(Map.Entry::getKey).findFirst().orElse(null);
                        for (Map<String, Object> p : phones) {
                            if (String.valueOf(p.get("id")).equals(ph.path("id").asText())) {
                                p.put("assigned_ext_num", num);
                            }
                        }
                    }
                    break;
                default:
                    break;
            }
            return n.toString();
        }

        @Override
        public String get(String url) throws IOException {
            return answer(url, null);
        }

        @Override
        public String post(String url, String jsonBody) throws IOException {
            return answer(url, jsonBody);
        }
    }

    static class MemStore implements PhoneRow.Store {
        final Map<String, PhoneRow> rows = new LinkedHashMap<>();
        final List<PhoneRow.PendingMove> moves = new ArrayList<>();
        private long next = 1;

        @Override
        public PhoneRow byUuid(String uuid) {
            return rows.values().stream().filter(r -> r.uuid.equals(uuid)).findFirst().orElse(null);
        }

        @Override
        public PhoneRow byMac(String mac) {
            return rows.get(mac);
        }

        @Override
        public List<PhoneRow> all(boolean includeRemoved) {
            return new ArrayList<>(rows.values());
        }

        @Override
        public List<PhoneRow> ofPbx(long pbxId) {
            List<PhoneRow> out = new ArrayList<>();
            for (PhoneRow r : rows.values()) {
                if (r.pbxId != null && r.pbxId == pbxId) {
                    out.add(r);
                }
            }
            return out;
        }

        @Override
        public void insert(PhoneRow r) {
            r.id = next++;
            rows.put(r.mac, r);
        }

        @Override
        public void update(PhoneRow r) {
            rows.put(r.mac, r);
        }

        @Override
        public List<PhoneRow.PendingMove> pendingMoves(Instant since) {
            return new ArrayList<>(moves);
        }

        @Override
        public PhoneRow.PendingMove pendingMove(String jobUuid) {
            return moves.stream().filter(m -> m.jobUuid.equals(jobUuid)).findFirst().orElse(null);
        }
    }

    static class Job {
        final String uuid;
        final String kind;
        final Mode mode;
        final List<String> steps = new ArrayList<>();
        JobState state = JobState.RUNNING;
        String result;
        String error;

        Job(String uuid, String kind, Mode mode) {
            this.uuid = uuid;
            this.kind = kind;
            this.mode = mode;
        }
    }

    static class RecJobs implements JobService {
        final List<Job> jobs = new ArrayList<>();
        final Mode mode;
        final MemStore moveStore;
        final MutableClock clock;

        RecJobs(Mode mode, MemStore moveStore, MutableClock clock) {
            this.mode = mode;
            this.moveStore = moveStore;
            this.clock = clock;
        }

        @Override
        public String start(String resourceType, String resourceUuid, String kind, Mode m, String request, Long userId) {
            Job j = new Job("job-" + (jobs.size() + 1), kind, m);
            jobs.add(j);
            if (PhoneFlows.KIND_MOVE.equals(kind) && moveStore != null) {
                moveStore.moves.add(new PhoneRow.PendingMove(j.uuid, resourceUuid, clock.instant(), "Running"));
            }
            return j.uuid;
        }

        Job job(String uuid) {
            return jobs.stream().filter(j -> j.uuid.equals(uuid)).findFirst().orElseThrow();
        }

        Job last() {
            return jobs.get(jobs.size() - 1);
        }

        @Override
        public void step(String jobUuid, String step, String state) {
            job(jobUuid).steps.add(step + ": " + state);
        }

        @Override
        public void vendorRef(String jobUuid, String vendorRef) {
        }

        @Override
        public void finish(String jobUuid, JobState state, String result, String error) {
            Job j = job(jobUuid);
            j.state = state;
            j.result = result;
            j.error = error;
            if (moveStore != null) {
                moveStore.moves.removeIf(m -> m.jobUuid.equals(jobUuid) && state == JobState.COMPLETED);
                for (int i = 0; i < moveStore.moves.size(); i++) {
                    PhoneRow.PendingMove m = moveStore.moves.get(i);
                    if (m.jobUuid.equals(jobUuid)) {
                        moveStore.moves.set(i, new PhoneRow.PendingMove(m.jobUuid, m.phoneUuid, m.started, state.db()));
                    }
                }
            }
        }
    }

    static class RecHistory implements HistoryService {
        final List<String> events = new ArrayList<>();

        @Override
        public void record(String resourceType, String resourceUuid, String eventType, String description, Long userId) {
            events.add(eventType + " " + description);
        }

        boolean has(String eventType) {
            return events.stream().anyMatch(e -> e.startsWith(eventType + " "));
        }
    }
}
