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
package org.apache.cloudstack.voice.rating;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.PatternSyntaxException;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.cloudstack.voice.rating.api.command.ChangeVoiceTrunkOfferingCmd;
import org.apache.cloudstack.voice.rating.api.command.CreateVoiceCategoryRuleCmd;
import org.apache.cloudstack.voice.rating.api.command.CreateVoiceOfferingCmd;
import org.apache.cloudstack.voice.rating.api.command.DeleteVoiceCategoryRuleCmd;
import org.apache.cloudstack.voice.rating.api.command.DeleteVoiceOfferingCmd;
import org.apache.cloudstack.voice.rating.api.command.ListVoiceCategoryRulesCmd;
import org.apache.cloudstack.voice.rating.api.command.ListVoiceOfferingsCmd;
import org.apache.cloudstack.voice.rating.api.command.ListVoiceTrunkOfferingsCmd;
import org.apache.cloudstack.voice.rating.api.command.TestVoiceRatingCmd;
import org.apache.cloudstack.voice.rating.api.command.UpdateVoiceCategoryRuleCmd;
import org.apache.cloudstack.voice.rating.api.command.UpdateVoiceOfferingCmd;
import org.apache.cloudstack.voice.rating.api.response.VoiceCategoryRuleResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceOfferingDidPriceResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceOfferingDomainResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceOfferingRateResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceOfferingResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceRatingTestResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceTrunkOfferingResponse;
import org.apache.cloudstack.voice.rating.engine.CategoryRule;
import org.apache.cloudstack.voice.rating.engine.Categories;
import org.apache.cloudstack.voice.rating.engine.CdrLine;
import org.apache.cloudstack.voice.rating.engine.OfferingRules;
import org.apache.cloudstack.voice.rating.engine.RateCard;
import org.apache.cloudstack.voice.rating.engine.RateRow;
import org.apache.cloudstack.voice.rating.engine.RatingEngine;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.CallToRate;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.OfferingRef;
import org.apache.cloudstack.voice.spi.RatedCall;
import org.apache.cloudstack.voice.spi.ResourceOwnerResolver;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.VoiceAccess;
import org.apache.cloudstack.voice.spi.VoiceOfferingService;
import org.apache.cloudstack.voice.spi.VoiceRatingService;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.db.GlobalLock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The rating lane: offerings (rate cards), the dated trunk to offering history, category rules, the tester, and the SPI the numbers and CDR lanes call
 * ({@link VoiceOfferingService}, {@link VoiceRatingService}). The charging itself is the pure {@link RatingEngine}; this class only loads its inputs.
 */
public class VoiceRatingManagerImpl extends ManagerBase implements VoiceRatingManager, VoiceOfferingService, VoiceRatingService, ResourceOwnerResolver, Configurable {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static final ConfigKey<String> OfferingDefault = new ConfigKey<>("Advanced", String.class, "voice.offering.default", "",
            "ID of the Voice offering for calls and DIDs that have no trunk (a DID routed only to a dialplan, call flow, voicemail or PSTN). Empty: those rows get rate_error=no_offering.",
            true, ConfigKey.Scope.Domain);

    static final String OFFERING_BY_UUID = "SELECT * FROM cloud.voice_offering WHERE uuid = ? AND removed IS NULL";
    static final String OFFERING_BY_ID = "SELECT * FROM cloud.voice_offering WHERE id = ? AND removed IS NULL";
    static final String OFFERING_LIST = "SELECT * FROM cloud.voice_offering WHERE removed IS NULL ORDER BY name, id";
    static final String RATES_OF = "SELECT * FROM cloud.voice_offering_rate WHERE offering_id = ?";
    static final String DID_PRICES_OF = "SELECT * FROM cloud.voice_offering_did_price WHERE offering_id = ?";
    static final String DOMAINS_OF = "SELECT d.id AS id, d.uuid AS uuid, d.name AS name FROM cloud.voice_offering_domain od JOIN cloud.domain d ON d.id = od.domain_id WHERE od.offering_id = ?";
    static final String DOMAIN_BY_UUID = "SELECT id FROM cloud.domain WHERE uuid = ? AND removed IS NULL";
    static final String AVAILABLE = "SELECT (SELECT COUNT(*) FROM cloud.voice_offering_domain WHERE offering_id = ?) AS listed, "
            + "(SELECT COUNT(*) FROM cloud.voice_offering_domain od JOIN cloud.domain dom ON dom.id = od.domain_id JOIN cloud.domain t ON t.id = ? "
            + "WHERE od.offering_id = ? AND t.path LIKE CONCAT(dom.path, '%')) AS covered";
    static final String TRUNK_COUNTS = "SELECT offering_id, COUNT(DISTINCT trunk_id) AS n FROM cloud.voice_trunk_offering "
            + "WHERE valid_from <= ? AND (valid_to IS NULL OR valid_to > ?) GROUP BY offering_id";
    static final String VISIBLE_OFFERINGS = "SELECT DISTINCT vto.offering_id AS offering_id, a.domain_id AS domain_id FROM cloud.voice_trunk_offering vto "
            + "JOIN cloud.voice_trunk t ON t.id = vto.trunk_id JOIN cloud.voice_assignment a ON a.subject_type = 'trunk' AND a.subject_key = COALESCE(t.sip_user, t.carrier_id) "
            + "WHERE a.voided IS NULL AND a.valid_to IS NULL AND vto.valid_from <= ? AND (vto.valid_to IS NULL OR vto.valid_to > ?)";
    static final String OFFERING_FOR = "SELECT o.id AS id, o.uuid AS uuid, o.name AS name FROM cloud.voice_trunk_offering t JOIN cloud.voice_offering o ON o.id = t.offering_id "
            + "WHERE t.trunk_id = ? AND t.valid_from <= ? AND (t.valid_to IS NULL OR t.valid_to > ?) ORDER BY t.valid_from DESC LIMIT 1";
    static final String WINDOWS_OF = "SELECT id, offering_id, valid_from, valid_to FROM cloud.voice_trunk_offering WHERE trunk_id = ? ORDER BY valid_from";
    static final String INSERT_WINDOW = "INSERT INTO cloud.voice_trunk_offering (trunk_id, offering_id, valid_from, valid_to, created_by, created, reason) VALUES (?,?,?,?,?,?,?)";
    static final String END_WINDOW = "UPDATE cloud.voice_trunk_offering SET valid_to = ? WHERE id = ?";
    static final String DELETE_WINDOW = "DELETE FROM cloud.voice_trunk_offering WHERE id = ?";
    static final String MARK_USED = "UPDATE cloud.voice_offering SET used = 1 WHERE id = ?";
    static final String TRUNK_BY_UUID = "SELECT id, uuid, type, COALESCE(sip_user, carrier_id) AS skey FROM cloud.voice_trunk WHERE uuid = ?";
    static final String TRUNK_BY_ID = "SELECT id, uuid, type, COALESCE(sip_user, carrier_id) AS skey FROM cloud.voice_trunk WHERE id = ?";
    static final String BILLED_CALLS = "SELECT COUNT(*) AS n FROM cloud.voice_cdr WHERE trunk_id = ? AND start_utc >= ? AND bill_snapshot_id IS NOT NULL";
    static final String UNBILLED_CALLS = "SELECT COUNT(*) AS n FROM cloud.voice_cdr WHERE trunk_id = ? AND start_utc >= ? AND bill_snapshot_id IS NULL";
    static final String APPLIED_FLOOR = "SELECT MAX(period_to) AS floor_at FROM cloud.voice_bill_snapshot WHERE domain_id = ? AND state = 'applied'";
    static final String TRUNK_HISTORY_BY_TRUNK = "SELECT vto.*, t.uuid AS trunk_uuid, COALESCE(t.sip_user, t.carrier_id) AS trunk_key, o.uuid AS offering_uuid, o.name AS offering_name "
            + "FROM cloud.voice_trunk_offering vto JOIN cloud.voice_trunk t ON t.id = vto.trunk_id JOIN cloud.voice_offering o ON o.id = vto.offering_id "
            + "WHERE t.uuid = ? ORDER BY vto.valid_from DESC, vto.id DESC LIMIT 1000";
    static final String TRUNK_HISTORY_BY_OFFERING = "SELECT vto.*, t.uuid AS trunk_uuid, COALESCE(t.sip_user, t.carrier_id) AS trunk_key, o.uuid AS offering_uuid, o.name AS offering_name "
            + "FROM cloud.voice_trunk_offering vto JOIN cloud.voice_trunk t ON t.id = vto.trunk_id JOIN cloud.voice_offering o ON o.id = vto.offering_id "
            + "WHERE o.uuid = ? ORDER BY vto.trunk_id, vto.valid_from DESC LIMIT 1000";
    static final String RULES_ENABLED = "SELECT * FROM cloud.voice_category_rule WHERE enabled = 1 ORDER BY priority, id";
    static final String RULES_ALL = "SELECT * FROM cloud.voice_category_rule ORDER BY priority, id";
    static final String RULE_BY_UUID = "SELECT * FROM cloud.voice_category_rule WHERE uuid = ?";
    static final String DID_PRICE = "SELECT monthly_ex FROM cloud.voice_offering_did_price WHERE offering_id = ? AND did_type = ?";

    @Inject
    private HistoryService history;
    @Inject
    private VoiceAccess access;
    @Inject
    private AssignmentService assignments;

    // ---------------------------------------------------------------- helpers

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private static Long userId() {
        return CallContext.current().getCallingUserId();
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    private static String plain(BigDecimal v) {
        return v == null ? null : v.stripTrailingZeros().toPlainString();
    }

    private static BigDecimal dec(Object o) {
        return o == null ? null : new BigDecimal(o.toString());
    }

    private static BigDecimal bd(JsonNode n, String field) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull() || v.asText().isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(v.asText().trim());
        } catch (NumberFormatException e) {
            throw refuse("Not a number: " + field + "=" + v.asText());
        }
    }

    private static Set<String> csv(String s) {
        Set<String> out = new LinkedHashSet<>();
        if (s != null) {
            for (String p : s.split(",")) {
                if (!p.isBlank()) {
                    out.add(p.trim().toLowerCase());
                }
            }
        }
        return out;
    }

    private Row offeringByUuid(String uuid) {
        Row o = uuid == null ? null : VoiceDb.queryOne(OFFERING_BY_UUID, uuid);
        if (o == null) {
            throw refuse("Voice offering not found: " + uuid);
        }
        return o;
    }

    private static boolean tableExists(String t) {
        return VoiceDb.tableExists(t);
    }

    // ---------------------------------------------------------------- offering rows to engine and API shapes

    static RateCard card(Row o) {
        Map<String, RateRow> rates = new LinkedHashMap<>();
        for (Row r : VoiceDb.query(RATES_OF, o.lng("id"))) {
            String cat = r.str("category");
            rates.put(cat, new RateRow(cat, "markup".equals(r.str("mode")), dec(r.get("flagfall_ex")), dec(r.get("inbound_per_min_ex")),
                    dec(r.get("outbound_per_min_ex")), dec(r.get("markup_multiplier"))));
        }
        Integer minutes = o.get("allowance_minutes") == null ? null : o.integer("allowance_minutes", 0);
        return new RateCard(o.lng("id", 0), o.str("name"), o.str("plan_type"), csv(o.str("plan_categories")), minutes, rates);
    }

    private VoiceOfferingResponse toResponse(Row o, Map<Long, Long> trunkCounts, boolean admin) {
        VoiceOfferingResponse r = new VoiceOfferingResponse();
        long id = o.lng("id", 0);
        r.id = o.str("uuid");
        r.name = o.str("name");
        r.displayText = o.str("display_text");
        r.trunkType = o.str("trunk_type");
        r.planType = o.str("plan_type");
        r.planCategories = o.str("plan_categories");
        r.allowanceMinutes = o.get("allowance_minutes") == null ? null : o.integer("allowance_minutes", 0);
        r.state = o.str("state");
        r.used = o.bool("used");
        r.trunks = trunkCounts.getOrDefault(id, 0L);
        r.created = date(o.instant("created"));
        if (admin) {
            for (Row d : VoiceDb.query(DOMAINS_OF, id)) {
                VoiceOfferingDomainResponse dr = new VoiceOfferingDomainResponse();
                dr.id = d.str("uuid");
                dr.name = d.str("name");
                r.domains.add(dr);
            }
        }
        for (Row x : VoiceDb.query(RATES_OF, id)) {
            VoiceOfferingRateResponse rr = new VoiceOfferingRateResponse();
            rr.category = x.str("category");
            rr.mode = x.str("mode");
            rr.flagfallEx = plain(dec(x.get("flagfall_ex")));
            rr.inboundPerMinEx = plain(dec(x.get("inbound_per_min_ex")));
            rr.outboundPerMinEx = plain(dec(x.get("outbound_per_min_ex")));
            rr.markupMultiplier = plain(dec(x.get("markup_multiplier")));
            r.rates.add(rr);
        }
        List<VoiceOfferingRateResponse> sorted = new ArrayList<>(r.rates);
        sorted.sort((a, b) -> Integer.compare(new ArrayList<>(Categories.RATED).indexOf(a.category), new ArrayList<>(Categories.RATED).indexOf(b.category)));
        r.rates = new LinkedHashSet<>(sorted);
        for (Row x : VoiceDb.query(DID_PRICES_OF, id)) {
            VoiceOfferingDidPriceResponse pr = new VoiceOfferingDidPriceResponse();
            pr.didType = x.str("did_type");
            pr.monthlyEx = plain(dec(x.get("monthly_ex")));
            r.didPrices.add(pr);
        }
        return r;
    }

    private Map<Long, Long> trunkCounts() {
        if (!tableExists("voice_trunk_offering")) {
            return Collections.emptyMap();
        }
        Instant now = Instant.now();
        Map<Long, Long> m = new HashMap<>();
        for (Row r : VoiceDb.query(TRUNK_COUNTS, now, now)) {
            m.put(r.lng("offering_id", 0), r.lng("n", 0));
        }
        return m;
    }

    // ---------------------------------------------------------------- request parsing

    private static Map<String, RateRow> parseRates(String json) {
        Map<String, RateRow> rates = new LinkedHashMap<>();
        try {
            JsonNode arr = MAPPER.readTree(json);
            if (!arr.isArray()) {
                throw refuse("rates must be a JSON array");
            }
            for (JsonNode n : arr) {
                String cat = n.path("category").asText("").trim().toLowerCase();
                boolean markup = "markup".equalsIgnoreCase(n.path("mode").asText("rate"));
                if (rates.put(cat, new RateRow(cat, markup, bd(n, "flagfall"), bd(n, "inbound"), bd(n, "outbound"), bd(n, "markup"))) != null) {
                    throw refuse("Category given twice: " + cat);
                }
            }
        } catch (java.io.IOException e) {
            throw refuse("rates is not valid JSON: " + e.getMessage());
        }
        return rates;
    }

    private static Map<String, BigDecimal> parseDidPrices(String json) {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        try {
            JsonNode o = MAPPER.readTree(json);
            if (!o.isObject()) {
                throw refuse("didprices must be a JSON object");
            }
            o.fields().forEachRemaining(e -> {
                if (!e.getValue().isNull() && !e.getValue().asText().isBlank()) {
                    try {
                        out.put(e.getKey(), new BigDecimal(e.getValue().asText().trim()));
                    } catch (NumberFormatException ex) {
                        throw refuse("Not a number: didprices." + e.getKey());
                    }
                }
            });
        } catch (java.io.IOException e) {
            throw refuse("didprices is not valid JSON: " + e.getMessage());
        }
        return out;
    }

    private List<Long> domainIds(List<String> uuids) {
        List<Long> ids = new ArrayList<>();
        for (String u : uuids == null ? new ArrayList<String>() : uuids) {
            if (StringUtils.isBlank(u)) {
                continue;
            }
            Row d = VoiceDb.queryOne(DOMAIN_BY_UUID, u.trim());
            if (d == null) {
                throw refuse("Domain not found: " + u);
            }
            ids.add(d.lng("id", 0));
        }
        return ids;
    }

    private void checkNameFree(String name, Long exceptId) {
        for (Row r : VoiceDb.query(OFFERING_LIST)) {
            if (r.str("name").equalsIgnoreCase(name) && (exceptId == null || r.lng("id", 0) != exceptId)) {
                throw refuse("An offering named '" + name + "' already exists");
            }
        }
    }

    // ---------------------------------------------------------------- offerings

    @Override
    public VoiceOfferingResponse createOffering(String name, String displayText, String trunkType, String planType, String planCategories, Integer allowanceMinutes,
            List<String> domainIds, String ratesJson, String didPricesJson, String sourceOfferingId) {
        if (StringUtils.isBlank(name)) {
            throw refuse("An offering needs a name");
        }
        checkNameFree(name.trim(), null);
        Row src = StringUtils.isBlank(sourceOfferingId) ? null : offeringByUuid(sourceOfferingId);
        Map<String, RateRow> rates = new LinkedHashMap<>();
        Map<String, BigDecimal> prices = new LinkedHashMap<>();
        List<Long> domains = new ArrayList<>();
        if (src != null) {
            rates.putAll(card(src).rates);
            for (Row p : VoiceDb.query(DID_PRICES_OF, src.lng("id", 0))) {
                prices.put(p.str("did_type"), dec(p.get("monthly_ex")));
            }
            for (Row d : VoiceDb.query(DOMAINS_OF, src.lng("id", 0))) {
                domains.add(d.lng("id", 0));
            }
        }
        if (ratesJson != null) {
            rates.putAll(parseRates(ratesJson));
        }
        if (didPricesJson != null) {
            prices = parseDidPrices(didPricesJson);
        }
        if (domainIds != null) {
            domains = domainIds(domainIds);
        }
        String type = StringUtils.defaultIfBlank(trunkType, src == null ? "sip" : src.str("trunk_type"));
        String plan = StringUtils.defaultIfBlank(planType, src == null ? "payg" : src.str("plan_type"));
        Set<String> cats = planCategories != null ? csv(planCategories) : csv(src == null ? "national,mobile" : src.str("plan_categories"));
        Integer minutes = allowanceMinutes != null ? allowanceMinutes : (src == null || src.get("allowance_minutes") == null ? null : src.integer("allowance_minutes", 0));
        if (!"allowance".equals(plan)) {
            minutes = null;
        }
        try {
            OfferingRules.validate(type, plan, cats, minutes, rates, prices);
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        String uuid = UUID.randomUUID().toString();
        long id = VoiceDb.insert("INSERT INTO cloud.voice_offering (uuid, name, display_text, trunk_type, plan_type, plan_categories, allowance_minutes, state, used, created, created_by) "
                + "VALUES (?,?,?,?,?,?,?,'active',0,?,?)", uuid, name.trim(), displayText != null ? displayText : (src == null ? null : src.str("display_text")), type, plan,
                String.join(",", cats), minutes, Instant.now(), userId());
        storeChildren(id, rates, prices, domains);
        history.record("offering", uuid, "created", src == null ? "Created offering " + name.trim() : "Created offering " + name.trim() + " as a copy of " + src.str("name"), userId());
        return one(uuid);
    }

    private void storeChildren(long id, Map<String, RateRow> rates, Map<String, BigDecimal> prices, List<Long> domains) {
        for (RateRow r : rates.values()) {
            VoiceDb.insert("INSERT INTO cloud.voice_offering_rate (offering_id, category, mode, flagfall_ex, inbound_per_min_ex, outbound_per_min_ex, markup_multiplier) VALUES (?,?,?,?,?,?,?)",
                    id, r.category, r.markup ? "markup" : "rate", r.flagfallEx, r.inboundPerMinEx, r.outboundPerMinEx, r.markup ? r.markupMultiplier : null);
        }
        for (Map.Entry<String, BigDecimal> p : prices.entrySet()) {
            VoiceDb.insert("INSERT INTO cloud.voice_offering_did_price (offering_id, did_type, monthly_ex) VALUES (?,?,?)", id, p.getKey(), p.getValue());
        }
        storeDomains(id, domains);
    }

    private void storeDomains(long id, List<Long> domains) {
        for (Long d : new LinkedHashSet<>(domains)) {
            VoiceDb.insert("INSERT INTO cloud.voice_offering_domain (offering_id, domain_id) VALUES (?,?)", id, d);
        }
    }

    private VoiceOfferingResponse one(String uuid) {
        return toResponse(offeringByUuid(uuid), trunkCounts(), true);
    }

    @Override
    public VoiceOfferingResponse updateOffering(String id, String name, String displayText, String state, String trunkType, String planType, String planCategories,
            Integer allowanceMinutes, List<String> domainIds, String ratesJson, String didPricesJson) {
        Row o = offeringByUuid(id);
        long oid = o.lng("id", 0);
        boolean touchesRateCard = trunkType != null || planType != null || planCategories != null || allowanceMinutes != null || ratesJson != null || didPricesJson != null;
        try {
            OfferingRules.checkEditable(o.bool("used"), touchesRateCard);
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        if (state != null && !"active".equals(state) && !"inactive".equals(state)) {
            throw refuse("State must be active or inactive");
        }
        if (name != null) {
            if (StringUtils.isBlank(name)) {
                throw refuse("An offering needs a name");
            }
            checkNameFree(name.trim(), oid);
        }
        if (touchesRateCard) {
            // draft: re-validate the whole card as it will be after the edit
            Map<String, RateRow> rates = ratesJson != null ? parseRates(ratesJson) : card(o).rates;
            Map<String, BigDecimal> prices = new LinkedHashMap<>();
            if (didPricesJson != null) {
                prices = parseDidPrices(didPricesJson);
            } else {
                for (Row p : VoiceDb.query(DID_PRICES_OF, oid)) {
                    prices.put(p.str("did_type"), dec(p.get("monthly_ex")));
                }
            }
            String type = StringUtils.defaultIfBlank(trunkType, o.str("trunk_type"));
            String plan = StringUtils.defaultIfBlank(planType, o.str("plan_type"));
            Set<String> cats = planCategories != null ? csv(planCategories) : csv(o.str("plan_categories"));
            Integer minutes = allowanceMinutes != null ? allowanceMinutes : (o.get("allowance_minutes") == null ? null : o.integer("allowance_minutes", 0));
            if (!"allowance".equals(plan)) {
                minutes = null;
            }
            try {
                OfferingRules.validate(type, plan, cats, minutes, rates, prices);
            } catch (IllegalArgumentException e) {
                throw refuse(e.getMessage());
            }
            VoiceDb.update("UPDATE cloud.voice_offering SET trunk_type = ?, plan_type = ?, plan_categories = ?, allowance_minutes = ? WHERE id = ? AND used = 0", type, plan, String.join(",", cats), minutes, oid);
            if (ratesJson != null) {
                VoiceDb.update("DELETE FROM cloud.voice_offering_rate WHERE offering_id = ?", oid);
                storeChildren(oid, rates, Collections.<String, BigDecimal>emptyMap(), Collections.<Long>emptyList());
            }
            if (didPricesJson != null) {
                VoiceDb.update("DELETE FROM cloud.voice_offering_did_price WHERE offering_id = ?", oid);
                storeChildren(oid, Collections.<String, RateRow>emptyMap(), prices, Collections.<Long>emptyList());
            }
        }
        if (name != null) {
            VoiceDb.update("UPDATE cloud.voice_offering SET name = ? WHERE id = ?", name.trim(), oid);
        }
        if (displayText != null) {
            VoiceDb.update("UPDATE cloud.voice_offering SET display_text = ? WHERE id = ?", displayText, oid);
        }
        if (state != null) {
            VoiceDb.update("UPDATE cloud.voice_offering SET state = ? WHERE id = ?", state, oid);
        }
        if (domainIds != null) {
            List<Long> domains = domainIds(domainIds);
            VoiceDb.update("DELETE FROM cloud.voice_offering_domain WHERE offering_id = ?", oid);
            storeDomains(oid, domains);
        }
        history.record("offering", id, "updated", "Updated offering " + o.str("name") + (touchesRateCard ? " (draft: rate card changed)" : ""), userId());
        return one(id);
    }

    @Override
    public boolean deleteOffering(String id) {
        Row o = offeringByUuid(id);
        try {
            OfferingRules.checkRemovable(o.bool("used"));
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        VoiceDb.update("UPDATE cloud.voice_offering SET removed = ? WHERE id = ? AND used = 0", Instant.now(), o.lng("id", 0));
        history.record("offering", id, "deleted", "Deleted draft offering " + o.str("name"), userId());
        return true;
    }

    @Override
    public List<VoiceOfferingResponse> listOfferings(String id, String keyword, String trunkType, String state, String availableForDomainId) {
        boolean admin = access.isRootAdmin();
        Set<Long> visible = null;
        if (!admin) {
            if (!access.enabledFor(access.callerDomainId()) || !tableExists("voice_trunk")) {
                return new ArrayList<>();
            }
            visible = new LinkedHashSet<>();
            Instant now = Instant.now();
            for (Row r : VoiceDb.query(VISIBLE_OFFERINGS, now, now)) {
                if (access.visibleDomain(r.lng("domain_id", 0))) {
                    visible.add(r.lng("offering_id", 0));
                }
            }
        }
        Long availableFor = null;
        if (StringUtils.isNotBlank(availableForDomainId)) {
            Row d = VoiceDb.queryOne(DOMAIN_BY_UUID, availableForDomainId);
            if (d == null) {
                throw refuse("Domain not found: " + availableForDomainId);
            }
            availableFor = d.lng("id", 0);
        }
        Map<Long, Long> counts = trunkCounts();
        List<VoiceOfferingResponse> out = new ArrayList<>();
        for (Row o : VoiceDb.query(OFFERING_LIST)) {
            long oid = o.lng("id", 0);
            if ((visible != null && !visible.contains(oid)) || (id != null && !id.equals(o.str("uuid"))) || (trunkType != null && !trunkType.equals(o.str("trunk_type")))
                    || (state != null && !state.equals(o.str("state"))) || (StringUtils.isNotBlank(keyword) && !o.str("name").toLowerCase().contains(keyword.toLowerCase()))) {
                continue;
            }
            if (availableFor != null && !availableTo(oid, availableFor)) {
                continue;
            }
            out.add(toResponse(o, counts, admin));
        }
        return out;
    }

    /** No domain rows: public. Otherwise the domain must be a listed domain or one of its children. */
    boolean availableTo(long offeringId, long domainId) {
        Row r = VoiceDb.queryOne(AVAILABLE, offeringId, domainId, offeringId);
        return r.lng("listed", 0) == 0 || r.lng("covered", 0) > 0;
    }

    // ---------------------------------------------------------------- trunk to offering history

    @Override
    public OfferingRef offeringFor(long trunkId, Instant instant) {
        Row r = VoiceDb.queryOne(OFFERING_FOR, trunkId, instant, instant);
        if (r == null) {
            return null;
        }
        OfferingRef ref = new OfferingRef();
        ref.id = r.lng("id", 0);
        ref.uuid = r.str("uuid");
        ref.name = r.str("name");
        return ref;
    }

    @Override
    public void startTrunkOffering(long trunkId, long offeringId, Instant from, Long actorUserId) {
        applyTrunkOffering(trunkId, offeringId, from == null ? Instant.now() : from, actorUserId, null);
    }

    /** Ends the window covering {@code from}, starts the new one (bounded by the next scheduled window) and flips the offering to used. Returns false for a no-op. */
    private boolean applyTrunkOffering(long trunkId, long offeringId, Instant from, Long actor, String reason) {
        GlobalLock lock = GlobalLock.getInternLock("voice.trunkoffering." + trunkId);
        try {
            if (!lock.lock(30)) {
                throw refuse("Another change of this trunk's offering is running. Try again.");
            }
            try {
                return applyLocked(trunkId, offeringId, from, actor, reason);
            } finally {
                lock.unlock();
            }
        } finally {
            lock.releaseRef();
        }
    }

    private boolean applyLocked(long trunkId, long offeringId, Instant from, Long actor, String reason) {
        Row o = VoiceDb.queryOne(OFFERING_BY_ID, offeringId);
        if (o == null || !"active".equals(o.str("state"))) {
            throw refuse("The offering is not active, so it cannot be given to a trunk");
        }
        Long domainId = null;
        Row trunk = tableExists("voice_trunk") ? VoiceDb.queryOne(TRUNK_BY_ID, trunkId) : null;
        if (trunk != null) {
            if (!trunk.str("type").equals(o.str("trunk_type"))) {
                throw refuse("The offering is for " + o.str("trunk_type") + " trunks but the trunk is " + trunk.str("type"));
            }
            domainId = assignments.resolve(SubjectType.TRUNK, trunk.str("skey"), from);
            if (domainId != null && !availableTo(offeringId, domainId)) {
                throw refuse("The offering is not available to the trunk's domain");
            }
        }
        if (tableExists("voice_cdr") && VoiceDb.queryOne(BILLED_CALLS, trunkId, from).lng("n", 0) > 0) {
            throw refuse("Calls on this trunk from that time are already billed. Pick a later effective time.");
        }
        if (domainId != null && tableExists("voice_bill_snapshot")) {
            Row f = VoiceDb.queryOne(APPLIED_FLOOR, domainId);
            Instant floor = f == null ? null : f.instant("floor_at");
            if (floor != null && from.isBefore(floor)) {
                throw refuse("The earliest effective time is the start of the oldest period without an applied Halo run: " + floor);
            }
        }
        Row cur = null;
        Row next = null;
        for (Row w : VoiceDb.query(WINDOWS_OF, trunkId)) {
            Instant vf = w.instant("valid_from");
            Instant vt = w.instant("valid_to");
            if (!vf.isAfter(from) && (vt == null || vt.isAfter(from))) {
                cur = w;
            } else if (vf.isAfter(from) && next == null) {
                next = w;
            }
        }
        if (cur != null && cur.lng("offering_id", 0) == offeringId) {
            return false;
        }
        if (cur != null) {
            if (cur.instant("valid_from").equals(from)) {
                VoiceDb.update(DELETE_WINDOW, cur.lng("id", 0));
            } else {
                VoiceDb.update(END_WINDOW, from, cur.lng("id", 0));
            }
        }
        VoiceDb.insert(INSERT_WINDOW, trunkId, offeringId, from, next == null ? null : next.instant("valid_from"), actor, Instant.now(), reason);
        VoiceDb.update(MARK_USED, offeringId);
        if (trunk != null) {
            history.record("trunk", trunk.str("uuid"), "offering", "Offering " + o.str("name") + " from " + from + (StringUtils.isBlank(reason) ? "" : ": " + reason), actor);
        }
        return true;
    }

    @Override
    public List<VoiceTrunkOfferingResponse> changeTrunkOffering(List<String> trunkIds, String offeringId, Date effective, String reason) {
        Row o = offeringByUuid(offeringId);
        if (!tableExists("voice_trunk")) {
            throw refuse("The numbers lane is not installed in this build, so there are no trunks to change");
        }
        Instant from = effective == null ? Instant.now() : effective.toInstant();
        List<Row> trunks = new ArrayList<>();
        for (String t : trunkIds) {
            Row tr = VoiceDb.queryOne(TRUNK_BY_UUID, t);
            if (tr == null) {
                throw refuse("Trunk not found: " + t);
            }
            trunks.add(tr);
        }
        List<VoiceTrunkOfferingResponse> out = new ArrayList<>();
        for (Row tr : trunks) {
            applyTrunkOffering(tr.lng("id", 0), o.lng("id", 0), from, userId(), reason);
            VoiceTrunkOfferingResponse r = new VoiceTrunkOfferingResponse();
            r.trunkId = tr.str("uuid");
            r.offeringId = o.str("uuid");
            r.offering = o.str("name");
            r.validFrom = date(from);
            r.reason = reason;
            long reset = 0L;
            if (tableExists("voice_cdr")) {
                // the CDR pass rates what has rated = NULL: unbilled calls of the trunk (and of numbers routed to it) from the effective time are rated again on the offering in force then
                reset = VoiceDb.update("UPDATE cloud.voice_cdr SET rated = NULL, charge_ex = NULL, plan_seconds = 0, rate_error = NULL WHERE bill_snapshot_id IS NULL AND rated IS NOT NULL AND start_utc >= ? "
                        + "AND (trunk_id = ? OR did_id IN (SELECT did_id FROM cloud.voice_did_trunk WHERE trunk_id = ?))", from, tr.lng("id", 0), tr.lng("id", 0));
            }
            r.rerateCalls = reset;
            out.add(r);
        }
        return out;
    }

    @Override
    public List<VoiceTrunkOfferingResponse> listTrunkOfferings(String trunkId, String offeringId) {
        List<VoiceTrunkOfferingResponse> out = new ArrayList<>();
        if (!tableExists("voice_trunk") || (StringUtils.isBlank(trunkId) && StringUtils.isBlank(offeringId))) {
            return out;
        }
        boolean admin = access.isRootAdmin();
        if (!admin && !access.enabledFor(access.callerDomainId())) {
            return out;
        }
        List<Row> rows = StringUtils.isNotBlank(trunkId) ? VoiceDb.query(TRUNK_HISTORY_BY_TRUNK, trunkId) : VoiceDb.query(TRUNK_HISTORY_BY_OFFERING, offeringId);
        for (Row r : rows) {
            if (!admin && !access.mayRead(assignments.resolve(SubjectType.TRUNK, r.str("trunk_key"), r.instant("valid_from")))) {
                continue;
            }
            VoiceTrunkOfferingResponse x = new VoiceTrunkOfferingResponse();
            x.trunkId = r.str("trunk_uuid");
            x.offeringId = r.str("offering_uuid");
            x.offering = r.str("offering_name");
            x.validFrom = date(r.instant("valid_from"));
            x.validTo = date(r.instant("valid_to"));
            x.reason = r.str("reason");
            out.add(x);
        }
        return out;
    }

    // ---------------------------------------------------------------- DID prices

    @Override
    public BigDecimal didPrice(long offeringId, String didType) {
        Row r = VoiceDb.queryOne(DID_PRICE, offeringId, didType);
        return r == null ? null : dec(r.get("monthly_ex"));
    }

    // ---------------------------------------------------------------- rating

    static List<CategoryRule> rules(List<Row> rows) {
        List<CategoryRule> out = new ArrayList<>();
        for (Row r : rows) {
            out.add(new CategoryRule(r.lng("id", 0), r.integer("priority", 0), r.str("direction"), r.str("rateplan_regex"), r.str("destination_regex"), r.str("source_regex"), r.str("category")));
        }
        return out;
    }

    @Override
    public List<RatedCall> rate(List<CallToRate> calls) {
        if (calls.isEmpty()) {
            return new ArrayList<>();
        }
        List<CategoryRule> rules = rules(VoiceDb.query(RULES_ENABLED));
        Map<Long, List<Row>> windows = new HashMap<>();
        Map<Long, RateCard> cards = new HashMap<>();
        Map<Long, Long> defaults = new HashMap<>();
        return RatingEngine.rate(calls, rules, c -> cardFor(c, windows, cards, defaults));
    }

    private RateCard cardFor(CallToRate c, Map<Long, List<Row>> windows, Map<Long, RateCard> cards, Map<Long, Long> defaults) {
        Long offeringId = null;
        if (c.trunkId != null) {
            for (Row w : windows.computeIfAbsent(c.trunkId, t -> VoiceDb.query(WINDOWS_OF, t))) {
                Instant vt = w.instant("valid_to");
                if (!w.instant("valid_from").isAfter(c.startUtc) && (vt == null || vt.isAfter(c.startUtc))) {
                    offeringId = w.lng("offering_id", 0);
                }
            }
        } else if (c.domainId != null) {
            offeringId = defaults.computeIfAbsent(c.domainId, d -> {
                String u = OfferingDefault.valueIn(d);
                Row o = StringUtils.isBlank(u) ? null : VoiceDb.queryOne(OFFERING_BY_UUID, u);
                return o == null ? -1L : o.lng("id", 0);
            });
        }
        if (offeringId == null || offeringId < 0) {
            return null;
        }
        return loadCard(offeringId, cards);
    }

    private RateCard loadCard(long offeringId, Map<Long, RateCard> cards) {
        RateCard cached = cards.get(offeringId);
        if (cached == null) {
            Row o = VoiceDb.queryOne(OFFERING_BY_ID, offeringId);
            if (o == null) {
                return null;
            }
            cached = card(o);
            cards.put(offeringId, cached);
        }
        return cached;
    }

    // ---------------------------------------------------------------- the tester

    @Override
    public List<VoiceRatingTestResponse> testRating(String cdrLines, String offeringId, String trunkId) {
        if (StringUtils.isBlank(offeringId) == StringUtils.isBlank(trunkId)) {
            throw refuse("Give either an offering or a trunk");
        }
        RateCard fixed = StringUtils.isBlank(offeringId) ? null : card(offeringByUuid(offeringId));
        Long trunk = null;
        if (fixed == null) {
            Row t = tableExists("voice_trunk") ? VoiceDb.queryOne(TRUNK_BY_UUID, trunkId) : null;
            if (t == null) {
                throw refuse("Trunk not found: " + trunkId);
            }
            trunk = t.lng("id", 0);
        }
        List<VoiceRatingTestResponse> out = new ArrayList<>();
        List<CallToRate> calls = new ArrayList<>();
        Map<Long, VoiceRatingTestResponse> byId = new HashMap<>();
        String[] lines = cdrLines.split("\\r?\\n");
        long n = 0;
        for (String line : lines) {
            if (line.isBlank() || CdrLine.isHeader(line)) {
                continue;
            }
            n++;
            VoiceRatingTestResponse r = new VoiceRatingTestResponse();
            r.line = (int) n;
            out.add(r);
            try {
                CdrLine l = CdrLine.parse(n, line);
                l.call.trunkId = trunk;
                calls.add(l.call);
                byId.put(n, r);
                r.callId = l.callId;
                r.dateTime = CdrLine.split(line.trim()).get(1);
                r.direction = l.call.direction;
                r.destination = l.call.destination;
                r.durationSeconds = l.call.durationSeconds;
                r.rateplan = l.call.rateplan;
                r.costEx = l.call.costEx.toPlainString();
            } catch (IllegalArgumentException e) {
                r.error = e.getMessage();
            }
        }
        List<CategoryRule> rules = rules(VoiceDb.query(RULES_ENABLED));
        Map<Long, List<Row>> windows = new HashMap<>();
        Map<Long, RateCard> cards = new HashMap<>();
        Map<Long, Long> defaults = new HashMap<>();
        final RateCard use = fixed;
        List<RatedCall> rated = RatingEngine.rate(calls, rules, c -> use != null ? use : cardFor(c, windows, cards, defaults));
        for (RatedCall rc : rated) {
            VoiceRatingTestResponse r = byId.get(rc.cdrId);
            r.category = rc.category;
            r.offering = rc.offeringId == null ? null : (use != null ? use.name : loadCard(rc.offeringId, cards).name);
            r.chargeEx = rc.chargeEx == null ? null : rc.chargeEx.toPlainString();
            r.planSeconds = rc.planSeconds;
            r.rateError = rc.rateError;
        }
        return out;
    }

    // ---------------------------------------------------------------- category rules

    private static VoiceCategoryRuleResponse toResponse(Row r) {
        VoiceCategoryRuleResponse x = new VoiceCategoryRuleResponse();
        x.id = r.str("uuid");
        x.priority = r.integer("priority", 0);
        x.direction = r.str("direction");
        x.rateplanRegex = r.str("rateplan_regex");
        x.destinationRegex = r.str("destination_regex");
        x.sourceRegex = r.str("source_regex");
        x.category = r.str("category");
        x.description = r.str("description");
        x.enabled = r.bool("enabled");
        return x;
    }

    @Override
    public List<VoiceCategoryRuleResponse> listCategoryRules() {
        List<VoiceCategoryRuleResponse> out = new ArrayList<>();
        for (Row r : VoiceDb.query(RULES_ALL)) {
            out.add(toResponse(r));
        }
        return out;
    }

    private static String regex(String v) {
        if (StringUtils.isBlank(v)) {
            return null;
        }
        try {
            CategoryRule.validate(v);
        } catch (PatternSyntaxException e) {
            throw refuse("Not a valid regular expression: " + v + " (" + e.getDescription() + ")");
        }
        return v;
    }

    private static String dir(String v) {
        if (StringUtils.isBlank(v)) {
            return null;
        }
        if (!"in".equals(v) && !"out".equals(v)) {
            throw refuse("Direction must be in or out");
        }
        return v;
    }

    private static String target(String c) {
        if (c == null || !Categories.RULE_TARGETS.contains(c)) {
            throw refuse("Category must be one of " + Categories.RULE_TARGETS);
        }
        return c;
    }

    @Override
    public VoiceCategoryRuleResponse createCategoryRule(Integer priority, String direction, String rateplanRegex, String destinationRegex, String sourceRegex, String category,
            String description, Boolean enabled) {
        if (priority == null) {
            throw refuse("A rule needs a priority");
        }
        String uuid = UUID.randomUUID().toString();
        VoiceDb.insert("INSERT INTO cloud.voice_category_rule (uuid, priority, direction, rateplan_regex, destination_regex, source_regex, category, description, enabled) VALUES (?,?,?,?,?,?,?,?,?)",
                uuid, priority, dir(direction), regex(rateplanRegex), regex(destinationRegex), regex(sourceRegex), target(category), description, enabled == null || enabled);
        history.record("offering", "category-rules", "rule", "Added category rule " + priority + " -> " + category, userId());
        return toResponse(VoiceDb.queryOne(RULE_BY_UUID, uuid));
    }

    @Override
    public VoiceCategoryRuleResponse updateCategoryRule(String id, Integer priority, String direction, String rateplanRegex, String destinationRegex, String sourceRegex,
            String category, String description, Boolean enabled) {
        Row r = VoiceDb.queryOne(RULE_BY_UUID, id);
        if (r == null) {
            throw refuse("Category rule not found: " + id);
        }
        VoiceDb.update("UPDATE cloud.voice_category_rule SET priority = ?, direction = ?, rateplan_regex = ?, destination_regex = ?, source_regex = ?, category = ?, description = ?, enabled = ? WHERE id = ?",
                priority != null ? priority : r.integer("priority", 0), direction != null ? dir(direction) : r.str("direction"),
                rateplanRegex != null ? regex(rateplanRegex) : r.str("rateplan_regex"), destinationRegex != null ? regex(destinationRegex) : r.str("destination_regex"),
                sourceRegex != null ? regex(sourceRegex) : r.str("source_regex"), category != null ? target(category) : r.str("category"),
                description != null ? description : r.str("description"), enabled != null ? enabled : r.bool("enabled"), r.lng("id", 0));
        history.record("offering", "category-rules", "rule", "Changed category rule " + id, userId());
        return toResponse(VoiceDb.queryOne(RULE_BY_UUID, id));
    }

    @Override
    public boolean deleteCategoryRule(String id) {
        Row r = VoiceDb.queryOne(RULE_BY_UUID, id);
        if (r == null) {
            throw refuse("Category rule not found: " + id);
        }
        VoiceDb.update("DELETE FROM cloud.voice_category_rule WHERE id = ?", r.lng("id", 0));
        history.record("offering", "category-rules", "rule", "Deleted category rule " + r.integer("priority", 0) + " -> " + r.str("category"), userId());
        return true;
    }

    // ---------------------------------------------------------------- ResourceOwnerResolver, commands, config

    @Override
    public boolean handles(String resourceType) {
        return "offering".equals(resourceType);
    }

    /** An offering belongs to no domain, so its History is Root Admin only. */
    @Override
    public Long domainOf(String resourceType, String resourceUuid) {
        return null;
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(CreateVoiceOfferingCmd.class);
        cmds.add(UpdateVoiceOfferingCmd.class);
        cmds.add(DeleteVoiceOfferingCmd.class);
        cmds.add(ListVoiceOfferingsCmd.class);
        cmds.add(ChangeVoiceTrunkOfferingCmd.class);
        cmds.add(ListVoiceTrunkOfferingsCmd.class);
        cmds.add(ListVoiceCategoryRulesCmd.class);
        cmds.add(CreateVoiceCategoryRuleCmd.class);
        cmds.add(UpdateVoiceCategoryRuleCmd.class);
        cmds.add(DeleteVoiceCategoryRuleCmd.class);
        cmds.add(TestVoiceRatingCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return VoiceRatingManager.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {OfferingDefault};
    }
}
