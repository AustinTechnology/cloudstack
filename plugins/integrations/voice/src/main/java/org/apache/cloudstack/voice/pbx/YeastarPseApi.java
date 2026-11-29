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

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.voice.yeastar.YeastarException;
import org.apache.cloudstack.voice.yeastar.YeastarReads;
import org.apache.cloudstack.voice.yeastar.YeastarSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** {@link PseApi} over a {@link YeastarSession}. Request bodies follow the Yeastar developer guide (YEASTAR-API-CONTRACT 3). */
public class YeastarPseApi implements PseApi {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int PAGE = 100;
    private final YeastarSession session;
    private final YeastarReads reads;

    public YeastarPseApi(YeastarSession session) {
        this.session = session;
        this.reads = new YeastarReads(session);
    }

    @Override
    public YeastarReads.SystemInfo systemInformation() {
        return reads.systemInformation();
    }

    @Override
    public YeastarReads.Capacity systemCapacity() {
        return reads.systemCapacity();
    }

    @Override
    public List<YeastarReads.Extension> extensions() {
        return reads.extensions();
    }

    @Override
    public List<YeastarReads.Trunk> trunks() {
        return reads.trunks();
    }

    private List<Named> named(String endpoint) {
        List<Named> out = new ArrayList<>();
        for (int page = 1;; page++) {
            JsonNode n = session.get(endpoint, session.page(page, PAGE));
            JsonNode data = n.path("data");
            if (!data.isArray() || data.size() == 0) {
                break;
            }
            for (JsonNode r : data) {
                out.add(new Named(r.path("id").asLong(), r.path("name").asText("")));
            }
            if (out.size() >= n.path("total_number").asInt(out.size()) || data.size() < PAGE) {
                break;
            }
        }
        return out;
    }

    @Override
    public List<Named> inboundRoutes() {
        return named("inbound_route/list");
    }

    @Override
    public List<Named> outboundRoutes() {
        return named("outbound_route/list");
    }

    private long created(String endpoint, ObjectNode body) {
        JsonNode r = session.post(endpoint, body);
        if (!r.has("id")) {
            throw new YeastarException(endpoint + " answered without an id");
        }
        return r.path("id").asLong();
    }

    @Override
    public long createRegisterTrunk(String name, String host, int port, String username, String password, String authName, String codecs) {
        ObjectNode b = MAPPER.createObjectNode();
        b.put("name", name);
        b.put("country", "general");
        b.put("type", "register");
        b.put("transport", "udp");
        b.put("hostname", host);
        b.put("port", port);
        b.put("domain", host);
        b.put("username", username);
        b.put("password", password);
        b.put("auth_name", authName);
        b.put("codec_sel", codecs);
        b.put("enb_rtp_keepalive", 1);
        return created("trunk/create", b);
    }

    @Override
    public long createExtension(String number, String firstName, String lastName, String email, String userPassword, String regPassword) {
        ObjectNode b = MAPPER.createObjectNode();
        b.put("type", "SIP");
        b.put("number", number);
        b.put("first_name", firstName);
        if (lastName != null) {
            b.put("last_name", lastName);
        }
        if (email != null) {
            b.put("email_addr", email);
        }
        b.put("user_password", userPassword);
        b.put("reg_name", number);
        b.put("reg_password", regPassword);
        b.put("concurrent_registrations", 1);
        b.put("presence_status", "available");
        return created("extension/create", b);
    }

    @Override
    public long createInboundRoute(String name, long trunkId, List<String> didPatterns, long defaultExtensionId) {
        ObjectNode b = MAPPER.createObjectNode();
        b.put("name", name);
        b.put("did_option", "patterns");
        ArrayNode patterns = b.putArray("did_pattern_list");
        for (String p : didPatterns) {
            patterns.addObject().put("did_pattern", p);
        }
        b.putArray("trunk_list").addObject().put("id", trunkId);
        b.put("def_dest", "extension");
        b.put("def_dest_value", String.valueOf(defaultExtensionId));
        return created("inbound_route/create", b);
    }

    @Override
    public long createOutboundRoute(String name, long trunkId, List<Long> extensionIds) {
        ObjectNode b = MAPPER.createObjectNode();
        b.put("name", name);
        b.putArray("trunk_list").addObject().put("id", trunkId);
        ArrayNode exts = b.putArray("ext_list");
        for (Long id : extensionIds) {
            ObjectNode e = exts.addObject();
            e.put("id", id);
            e.put("type", "extension");
        }
        ObjectNode pattern = b.putArray("dial_pattern_list").addObject();
        pattern.put("pattern", "X.");
        pattern.put("strip", 0);
        pattern.put("prepend", "");
        b.put("pin_protect", "disable");
        return created("outbound_route/create", b);
    }
}
