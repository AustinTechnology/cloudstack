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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.cloudstack.voice.yeastar.YeastarException;
import org.apache.cloudstack.voice.yeastar.YeastarReads;
import org.apache.cloudstack.voice.yeastar.YeastarSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The Yeastar {@code phone/*} calls of one PBX (YEASTAR-API-CONTRACT 3.5). Reads are {@code phone/search}, {@code phone/get} and
 * {@code auto_provisioning/compatibility}; writes are the four {@code phone/batch*} calls. Every write is one call for one phone, so a
 * partial success ({@code errcode 1}) is an error, never a half-applied batch.
 */
public class YeastarPhones {
    public static final String VENDOR = "Yealink";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** One row of {@code phone/search}, plus {@code provisioning_method} and {@code rps_pin} when read with {@code phone/get}. */
    public static class PhoneRec {
        public long id;
        public String mac;
        public String vendor;
        public String model;
        public String firmware;
        public String template;
        public String status;
        public String extNumber;
        public String extName;
        public String method;
        public String rpsPin;

        public boolean registered() {
            return "Registered".equalsIgnoreCase(status);
        }
    }

    private final YeastarSession session;

    public YeastarPhones(YeastarSession session) {
        this.session = session;
    }

    /** MAC as stored: 12 upper-case hex digits, no separators. Null when the text is not a MAC. */
    public static String normalizeMac(String mac) {
        if (mac == null) {
            return null;
        }
        String m = mac.replaceAll("[^0-9A-Fa-f]", "").toUpperCase(Locale.ROOT);
        return m.length() == 12 && mac.replaceAll("[0-9A-Fa-f:.-]", "").isEmpty() ? m : null;
    }

    private static String text(JsonNode n, String field) {
        String v = n.path(field).asText(null);
        return v == null || v.isEmpty() ? null : v;
    }

    private static PhoneRec rec(JsonNode r) {
        PhoneRec p = new PhoneRec();
        p.id = r.path("id").asLong();
        p.mac = normalizeMac(r.path("mac").asText(null));
        p.vendor = text(r, "vendor");
        p.model = text(r, "model");
        p.firmware = text(r, "firmware");
        p.template = text(r, "template_name");
        p.status = text(r, "assigned_ext_status");
        String ext = text(r, "assigned_ext_num");
        p.extNumber = ext == null || "Unassigned".equalsIgnoreCase(ext) ? null : ext;
        p.extName = text(r, "assigned_ext_name");
        p.method = text(r, "provisioning_method");
        p.rpsPin = text(r, "rps_pin");
        return p;
    }

    /** Every phone of the PBX, paged at 100 (a null {@code data} is an empty list). */
    public List<PhoneRec> search(String searchValue) {
        List<PhoneRec> out = new ArrayList<>();
        int page = 1;
        while (true) {
            Map<String, String> q = session.page(page, YeastarReads.PAGE_SIZE);
            if (searchValue != null) {
                q.put("search_value", searchValue);
            }
            JsonNode n = session.get("phone/search", q);
            JsonNode data = n.path("data");
            if (!data.isArray() || data.size() == 0) {
                break;
            }
            for (JsonNode row : data) {
                out.add(rec(row));
            }
            if (out.size() >= n.path("total_number").asInt(out.size()) || data.size() < YeastarReads.PAGE_SIZE) {
                break;
            }
            page++;
        }
        return out;
    }

    public PhoneRec findByMac(String mac) {
        for (PhoneRec p : search(mac)) {
            if (mac.equals(p.mac)) {
                return p;
            }
        }
        return null;
    }

    /** {@code phone/get}: the search row plus the provisioning method and the RPS PIN. */
    public PhoneRec get(long id) {
        JsonNode d = session.get("phone/get", Map.of("id", String.valueOf(id))).path("data");
        PhoneRec p = rec(d);
        if (p.id == 0) {
            p.id = id;
        }
        return p;
    }

    /** A model the PBX lists for Yealink; {@code type} is Deskphone, Conferencephone or DECT (null when the PBX does not say). */
    public static class ModelOpt {
        public String value;
        public String type;
    }

    /** A provisioning template: {@code name} is what batchcreate takes, {@code id} is the PBX's own value. */
    public static class TemplateOpt {
        public String id;
        public String name;
    }

    private JsonNode compat(String menu, String model) {
        Map<String, String> q = new java.util.LinkedHashMap<>();
        q.put("menu", menu);
        q.put("vendor", VENDOR);
        if (model != null) {
            q.put("model", model);
        }
        return session.get("auto_provisioning/compatibility", q).path("data");
    }

    static List<ModelOpt> parseModels(JsonNode data) {
        List<ModelOpt> out = new ArrayList<>();
        if (data.isArray()) {
            for (JsonNode o : data) {
                String v = text(o, "value");
                if (v != null) {
                    ModelOpt m = new ModelOpt();
                    m.value = v;
                    m.type = text(o, "type");
                    out.add(m);
                }
            }
        }
        return out;
    }

    static List<TemplateOpt> parseTemplates(JsonNode data) {
        List<TemplateOpt> out = new ArrayList<>();
        if (data.isArray()) {
            for (JsonNode o : data) {
                String name = text(o, "text");
                if (name != null) {
                    TemplateOpt t = new TemplateOpt();
                    t.name = name;
                    t.id = text(o, "value");
                    out.add(t);
                }
            }
        }
        return out;
    }

    /**
     * The method names only. The {@code text} of an autop_method option is the per-phone provisioning URL with its token, so it is never read, kept or
     * shown.
     */
    static List<String> parseMethods(JsonNode data) {
        List<String> out = new ArrayList<>();
        if (data.isArray()) {
            for (JsonNode o : data) {
                String v = text(o, "value");
                if (v != null) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    public List<ModelOpt> modelOptions() {
        return parseModels(compat("phone_model", null));
    }

    public List<String> models() {
        List<String> out = new ArrayList<>();
        for (ModelOpt m : modelOptions()) {
            out.add(m.value);
        }
        return out;
    }

    public List<TemplateOpt> templateOptions(String model) {
        return parseTemplates(compat("phone_template", model));
    }

    /** Template names this PBX offers for the model ({@code YSDP_*} are the built-in ones). */
    public List<String> templates(String model) {
        List<String> out = new ArrayList<>();
        for (TemplateOpt t : templateOptions(model)) {
            out.add(t.name);
        }
        return out;
    }

    /** Provisioning methods this PBX offers for the model: {@code pnp}, {@code dhcp}, {@code rps}, {@code rps_fqdn}, ... */
    public List<String> methods(String model) {
        return parseMethods(compat("autop_method", model));
    }

    public List<YeastarReads.Extension> extensions() {
        return new YeastarReads(session).extensions();
    }

    /** The Yeastar extension id for an extension number ({@code id} differs from the number), or null. */
    public Long extensionId(String number) {
        for (YeastarReads.Extension e : extensions()) {
            if (number.equals(e.number)) {
                return e.id;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- writes

    private static ObjectNode createBody(String model, String template, String method, String mac, long extId) {
        ObjectNode b = MAPPER.createObjectNode();
        b.put("vendor", VENDOR);
        b.put("model", model);
        b.put("template_name", template);
        b.put("provisioning_method", method);
        ObjectNode ph = b.putArray("phone_list").addObject();
        ph.put("mac", mac);
        ph.put("ext_id", extId);
        return b;
    }

    /** The body {@link #batchCreate} would send, for the dry-run record. */
    public static String createPayload(String model, String template, String method, String mac, long extId) {
        return createBody(model, template, method, mac, extId).toString();
    }

    public void batchCreate(String model, String template, String method, String mac, long extId) {
        session.post("phone/batchcreate", createBody(model, template, method, mac, extId));
    }

    private static ObjectNode updateBody(long phoneId, String mac, long extId) {
        ObjectNode b = MAPPER.createObjectNode();
        b.putArray("batch_id_list").add(phoneId);
        ObjectNode ph = b.putArray("phone_list").addObject();
        ph.put("id", phoneId);
        ph.put("mac", mac);
        ph.put("ext_id", extId);
        return b;
    }

    public static String updatePayload(long phoneId, String mac, long extId) {
        return updateBody(phoneId, mac, extId).toString();
    }

    /** Changes the extension only; the API cannot change method, template or model (a different method is delete plus create). */
    public void batchUpdate(long phoneId, String mac, long extId) {
        session.post("phone/batchupdate", updateBody(phoneId, mac, extId));
    }

    private static ObjectNode ids(long phoneId) {
        ObjectNode b = MAPPER.createObjectNode();
        ArrayNode a = b.putArray("batch_id_list");
        a.add(phoneId);
        return b;
    }

    public static String idsPayload(long phoneId) {
        return ids(phoneId).toString();
    }

    public void batchReprovision(long phoneId) {
        session.post("phone/batchreprovision", ids(phoneId));
    }

    public void batchReboot(long phoneId) {
        session.post("phone/batchreboot", ids(phoneId));
    }

    public void batchDelete(long phoneId) {
        session.post("phone/batchdelete", ids(phoneId));
    }

    /** A vendor message that is safe to show: the Yeastar errcode and text, never a credential. */
    public static String message(RuntimeException e) {
        return e instanceof YeastarException ? e.getMessage() : "The PBX call failed: " + e.getMessage();
    }
}
