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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.voice.carrier.CarrierTeams;
import org.apache.cloudstack.voice.carrier.CarrierTeamsProduct;
import org.apache.cloudstack.voice.spi.CallPriority;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The Teams facet of the OTW carrier (DESIGN 2.3, 7.3): Direct Routing products and Operator Connect tenants, which CloudStack models as trunks.
 * Reads are LIVE in the contract; the add, channel and cancel forms are FORM evidence (read from the page, never submitted), so the lab proves them.
 *
 * <p>The product page carries several forms that post to the same URL (channels, cancel, the pre-active DNS and verification forms). The channel
 * form is picked by its {@code channels} field and the cancel form by its id, never by position: picking the wrong one would cancel a product,
 * which is immediate and irreversible.</p>
 */
public class OtwTeams implements CarrierTeams {
    static final String DR_LIST = "/voice/ms_teams/direct_routing/filter_json_list";
    static final String OC_LIST = "/voice/ms_teams/operator_connect/filter_json_list";
    static final String DR_ADD = "/voice/ms_teams/direct_routing/add";
    static final String OC_ADD = "/voice/ms_teams/operator_connect/add";

    private final OtwSession session;

    public OtwTeams(OtwSession session) {
        this.session = session;
    }

    @Override
    public List<CarrierTeamsProduct> directRouting() {
        return parseDr(session.getJson(DR_LIST, null, CallPriority.LIST));
    }

    @Override
    public List<CarrierTeamsProduct> operatorConnect() {
        return parseOc(session.getJson(OC_LIST, null, CallPriority.LIST));
    }

    static List<CarrierTeamsProduct> parseDr(JsonNode json) {
        List<CarrierTeamsProduct> out = new ArrayList<>();
        for (JsonNode r : json.path("results")) {
            CarrierTeamsProduct p = new CarrierTeamsProduct();
            p.type = "teams_dr";
            p.carrierId = text(r, "otw_service_id");
            p.domain = text(r, "ms_teams_domain");
            p.state = text(r, "state");
            p.channels = r.hasNonNull("channels") ? r.get("channels").asInt() : null;
            // a DR product sits on a SIP trunk; its SIP user travels in the neutral DTO's tenant field
            p.tenant = text(r.path("netsip_sip_trunk"), "sip_user_name");
            if (p.carrierId != null) {
                out.add(p);
            }
        }
        return out;
    }

    static List<CarrierTeamsProduct> parseOc(JsonNode json) {
        List<CarrierTeamsProduct> out = new ArrayList<>();
        for (JsonNode r : json.path("results")) {
            CarrierTeamsProduct p = new CarrierTeamsProduct();
            p.type = "teams_oc";
            p.carrierId = text(r, "domain");
            p.domain = text(r, "domain");
            p.tenant = text(r, "tenant");
            p.state = text(r, "state");
            if (p.carrierId != null) {
                out.add(p);
            }
        }
        return out;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() || v.asText().isEmpty() ? null : v.asText();
    }

    private static Set<String> ids(List<CarrierTeamsProduct> l) {
        Set<String> s = new LinkedHashSet<>();
        for (CarrierTeamsProduct p : l) {
            s.add(p.carrierId);
        }
        return s;
    }

    @Override
    public CarrierTeamsProduct addDirectRouting(String sipTrunk, int channels) {
        Set<String> before = ids(parseDr(session.getJson(DR_LIST, null, CallPriority.USER_WRITE)));
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("sip_trunk", sipTrunk);
        ch.put("channels", String.valueOf(channels));
        session.submit(DR_ADD, DR_ADD + "$", ch, null, null, null, CallPriority.USER_WRITE);
        for (CarrierTeamsProduct p : parseDr(session.getJson(DR_LIST, null, CallPriority.USER_WRITE))) {
            if (!before.contains(p.carrierId)) {
                return p;
            }
        }
        throw new OtwException("The portal accepted the Teams Direct Routing product but it is not in the list yet; check the portal");
    }

    /** The form of the product page whose action is the product URL and that carries (or, for {@code cancel}, is named after) the wanted control. */
    static OtwForms.Form productForm(String page, String carrierId, boolean cancel) {
        String action = "/voice/ms_teams/direct_routing/" + java.util.regex.Pattern.quote(carrierId) + "$";
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(action);
        for (OtwForms.Form f : OtwForms.parse(page)) {
            if (f.action == null || !p.matcher(f.action).find()) {
                continue;
            }
            boolean hasChannels = f.fields.stream().anyMatch(x -> "channels".equals(x.name));
            boolean idCancel = f.id != null && f.id.toLowerCase(java.util.Locale.ROOT).contains("cancel");
            if (cancel ? idCancel && !hasChannels : hasChannels) {
                return f;
            }
        }
        throw new OtwException("The " + (cancel ? "cancel" : "channels") + " form was not found on the product page; nothing was sent");
    }

    @Override
    public void updateChannels(String carrierId, int channels) {
        String page = session.page("/voice/ms_teams/direct_routing/" + carrierId, CallPriority.USER_WRITE);
        OtwForms.Form form = productForm(page, carrierId, false);
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("channels", String.valueOf(channels));
        ch.put("submit", "update_channels");
        session.post(form, ch, null, null, CallPriority.USER_WRITE);
    }

    @Override
    public void cancelDirectRouting(String carrierId) {
        String page = session.page("/voice/ms_teams/direct_routing/" + carrierId, CallPriority.USER_WRITE);
        OtwForms.Form form = productForm(page, carrierId, true);
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("submit", "cancel");
        session.post(form, ch, null, null, CallPriority.USER_WRITE);
    }

    @Override
    public CarrierTeamsProduct addOperatorConnect(String tenantDomain) {
        Set<String> before = ids(parseOc(session.getJson(OC_LIST, null, CallPriority.USER_WRITE)));
        Map<String, Object> ch = new LinkedHashMap<>();
        ch.put("teams_tenant", tenantDomain);
        session.submit(OC_ADD, OC_ADD + "$", ch, null, null, null, CallPriority.USER_WRITE);
        for (CarrierTeamsProduct p : parseOc(session.getJson(OC_LIST, null, CallPriority.USER_WRITE))) {
            if (!before.contains(p.carrierId)) {
                return p;
            }
        }
        throw new OtwException("The portal accepted the Operator Connect tenant but it is not in the list yet; check the portal");
    }
}
