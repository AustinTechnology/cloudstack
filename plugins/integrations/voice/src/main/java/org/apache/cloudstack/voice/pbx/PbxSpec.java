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
package org.apache.cloudstack.voice.pbx;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * What the Provision PBX wizard and {@code configureVoicePbx} ask for (DESIGN 7.1): the trunk, the extensions, the DIDs and the default
 * destination. It never holds a secret, so it is stored as JSON in {@code voice_pbx_spec} and a failed setup resumes from it.
 */
public class PbxSpec {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern EXT_NUMBER = Pattern.compile("\\d{2,6}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    public static class Ext {
        public String number;
        public String name;
        public String email;

        public Ext() {
        }

        public Ext(String number, String name, String email) {
            this.number = number;
            this.name = name;
            this.email = email;
        }
    }

    /** The administrator's e-mail address on the PBX (required by the Yeastar setup wizard). */
    public String adminEmail;
    /** Use an existing OTW trunk of the customer (its SIP user); empty creates a new one from {@link #offeringId}. */
    public String trunkSipUser;
    /** The rate card (voice_offering uuid) for a new trunk. */
    public String offeringId;
    public List<Ext> extensions = new ArrayList<>();
    /** Numbers to route to this PBX, E.164 digits (the carrier delivers them as {@code 61...}). */
    public List<String> dids = new ArrayList<>();
    /** The extension that rings for the DIDs; defaults to the first extension. */
    public String defaultExtension;

    /** E.164 digits without the plus sign: {@code 0862884915}, {@code +61 8 6288 4915} and {@code 61862884915} are the same number. */
    public static String normaliseNumber(String raw) {
        String d = StringUtils.defaultString(raw).replaceAll("[\\s()\\-+]", "");
        if (d.startsWith("0") && !d.startsWith("00")) {
            d = "61" + d.substring(1);
        }
        if (!d.matches("\\d{8,15}")) {
            throw new IllegalArgumentException("Not a valid number: " + raw);
        }
        return d;
    }

    public static PbxSpec parse(String json) {
        PbxSpec s = new PbxSpec();
        if (StringUtils.isBlank(json)) {
            return s;
        }
        try {
            JsonNode n = MAPPER.readTree(json);
            s.adminEmail = text(n, "adminEmail");
            s.trunkSipUser = text(n, "trunkSipUser");
            s.offeringId = text(n, "offeringId");
            s.defaultExtension = text(n, "defaultExtension");
            for (JsonNode e : n.path("extensions")) {
                s.extensions.add(new Ext(text(e, "number"), text(e, "name"), text(e, "email")));
            }
            for (JsonNode d : n.path("dids")) {
                s.dids.add(d.asText());
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("The PBX configuration is not valid JSON");
        }
        return s;
    }

    private static String text(JsonNode n, String field) {
        return StringUtils.trimToNull(n.path(field).asText(null));
    }

    public String toJson() {
        ObjectNode o = MAPPER.createObjectNode();
        o.put("adminEmail", adminEmail);
        o.put("trunkSipUser", trunkSipUser);
        o.put("offeringId", offeringId);
        o.put("defaultExtension", defaultExtension);
        ArrayNode es = o.putArray("extensions");
        for (Ext e : extensions) {
            ObjectNode x = es.addObject();
            x.put("number", e.number);
            x.put("name", e.name);
            x.put("email", e.email);
        }
        ArrayNode ds = o.putArray("dids");
        dids.forEach(ds::add);
        return o.toString();
    }

    /** This spec extended by {@code other}: extensions by number (the newer wins), numbers added, and the newer scalar values where given. */
    public PbxSpec merge(PbxSpec other) {
        PbxSpec m = new PbxSpec();
        m.adminEmail = other.adminEmail != null ? other.adminEmail : adminEmail;
        m.trunkSipUser = other.trunkSipUser != null ? other.trunkSipUser : trunkSipUser;
        m.offeringId = other.offeringId != null ? other.offeringId : offeringId;
        m.defaultExtension = other.defaultExtension != null ? other.defaultExtension : defaultExtension;
        java.util.Map<String, Ext> byNumber = new java.util.LinkedHashMap<>();
        for (Ext e : extensions) {
            byNumber.put(e.number, e);
        }
        for (Ext e : other.extensions) {
            byNumber.put(e.number, e);
        }
        m.extensions.addAll(byNumber.values());
        java.util.Set<String> numbers = new java.util.LinkedHashSet<>(dids);
        numbers.addAll(other.dids);
        m.dids.addAll(numbers);
        return m;
    }

    /** Checks the shape and returns the spec with numbers normalised. Throws {@link IllegalArgumentException} with a message for the administrator. */
    public PbxSpec validated() {
        PbxSpec v = new PbxSpec();
        v.adminEmail = adminEmail;
        v.trunkSipUser = trunkSipUser;
        v.offeringId = offeringId;
        Set<String> seen = new HashSet<>();
        for (Ext e : extensions) {
            if (e.number == null || !EXT_NUMBER.matcher(e.number).matches()) {
                throw new IllegalArgumentException("Extension numbers are 2 to 6 digits: " + e.number);
            }
            if (!seen.add(e.number)) {
                throw new IllegalArgumentException("Extension " + e.number + " is listed twice");
            }
            if (StringUtils.isBlank(e.name)) {
                throw new IllegalArgumentException("Extension " + e.number + " needs a name");
            }
            if (StringUtils.isNotBlank(e.email) && !EMAIL.matcher(e.email).matches()) {
                throw new IllegalArgumentException("Extension " + e.number + " has an invalid e-mail address");
            }
            v.extensions.add(new Ext(e.number, e.name.trim(), StringUtils.trimToNull(e.email)));
        }
        Set<String> dids = new HashSet<>();
        for (String d : this.dids) {
            String n = normaliseNumber(d);
            if (dids.add(n)) {
                v.dids.add(n);
            }
        }
        v.defaultExtension = StringUtils.defaultIfBlank(defaultExtension, v.extensions.isEmpty() ? null : v.extensions.get(0).number);
        if (v.defaultExtension != null && !seen.contains(v.defaultExtension)) {
            throw new IllegalArgumentException("The default extension " + v.defaultExtension + " is not in the extension list");
        }
        if (!v.dids.isEmpty() && v.defaultExtension == null) {
            throw new IllegalArgumentException("Numbers need an extension to ring: add at least one extension");
        }
        if (StringUtils.isNotBlank(adminEmail) && !EMAIL.matcher(adminEmail).matches()) {
            throw new IllegalArgumentException("The administrator e-mail address is not valid");
        }
        if (v.adminEmail != null) {
            v.adminEmail = v.adminEmail.trim();
        }
        return v;
    }
}
