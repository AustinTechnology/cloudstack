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
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.voice.carrier.CarrierOrdering;
import org.apache.cloudstack.voice.carrier.CarrierOrderResult;
import org.apache.cloudstack.voice.carrier.CarrierQuote;
import org.apache.cloudstack.voice.spi.CallPriority;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The OTW ordering facet (DESIGN 2.3, OTW-API-CONTRACT section 5). Every quote is a free POST; {@link #confirm} is the one billable POST and is
 * sent once, with {@link OtwSession#send}, never retried. Only the three known confirm actions are ever posted, whatever a page offers.
 * Vanity numbers do not exist: OTW allocates the number.
 */
public class OtwOrdering implements CarrierOrdering {
    static final String GEO_QUOTE = "/voice/ordering/indial";
    static final String SPECIAL_QUOTE = "/voice/ordering/special_indial";
    static final String MOBILE_QUOTE = "/voice/ordering/mobile/indial";
    private static final Pattern CONFIRM_ACTION = Pattern.compile("^/voice/ordering/(indial|special_indial|mobile/indial)_confirm$");
    private static final Pattern PRICE = Pattern.compile("Price per month:\\s*\\$?\\s*([\\d.,]+)");
    private static final Pattern SETUP = Pattern.compile("Setup fee:\\s*\\$?\\s*([\\d.,]+)");
    private static final Pattern SUCCESS = Pattern.compile("Ordering success:\\s*([0-9#]+)");

    /** The confirm POST may have been applied: a transport failure or an HTTP error after it was sent. Never retry it; look at the DID list. */
    public static class OutcomeUnknown extends OtwException {
        private static final long serialVersionUID = 1L;

        public OutcomeUnknown(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Spring factory: one facet per provider session. */
    public static class Factory implements OtwFacetFactories.Ordering {
        @Override
        public CarrierOrdering create(OtwSession session) {
            return new OtwOrdering(session);
        }
    }

    private final OtwSession session;

    public OtwOrdering(OtwSession session) {
        this.session = session;
    }

    @Override
    public List<Map<String, String>> suburbLookup(String term) {
        List<String[]> q = new ArrayList<>();
        q.add(new String[] {"term", term});
        JsonNode n = session.getJson("/voice/ordering/suburb_lookup", q, CallPriority.USER_READ);
        List<Map<String, String>> out = new ArrayList<>();
        for (JsonNode s : n) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("value", s.path("value").asText());
            m.put("szu", s.path("SZU").asText());
            out.add(m);
        }
        return out;
    }

    @Override
    public List<Map<String, String>> emergencyLocations(String search) {
        List<String[]> q = OtwDataTables.simple(0, 100, search);
        q.add(new String[] {"search", search == null ? "" : search});
        JsonNode n = session.getJson("/voice/ordering/json_locations", q, CallPriority.USER_READ);
        List<Map<String, String>> out = new ArrayList<>();
        for (JsonNode r : n.path("results")) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("id", r.path("id").asText());
            m.put("text", r.path("text").asText());
            List<String> missing = new ArrayList<>();
            for (JsonNode f : r.path("missing_fields")) {
                missing.add(f.asText());
            }
            m.put("missing", String.join(",", missing));
            out.add(m);
        }
        return out;
    }

    @Override
    public CarrierQuote quoteGeographic(String suburb, String ipndLocation, int rangeSize) {
        if (rangeSize != 1 && rangeSize != 10 && rangeSize != 100) {
            throw new OtwException("A geographic order is for 1, 10 or 100 numbers");
        }
        if (suburb == null || suburb.trim().isEmpty() || ipndLocation == null || ipndLocation.trim().isEmpty()) {
            throw new OtwException("A geographic quote needs a suburb and an emergency location");
        }
        String szu = null;
        String exact = null;
        for (Map<String, String> s : suburbLookup(suburb.trim().split("\\s+")[0])) {
            if (s.get("value").equalsIgnoreCase(suburb.trim())) {
                szu = s.get("szu");
                exact = s.get("value");
                break;
            }
        }
        if (szu == null) {
            throw new OtwException("Suburb '" + suburb + "' not found: pick one from the suburb search, for example 'PERTH WA 6000'");
        }
        List<String[]> f = new ArrayList<>();
        f.add(new String[] {"szu", szu});
        f.add(new String[] {"suburb", exact});
        f.add(new String[] {"ipnd_location", ipndLocation.trim()});
        f.add(new String[] {"range_size", String.valueOf(rangeSize)});
        CarrierQuote q = quote(GEO_QUOTE, f, "geographic");
        q.rangeSize = rangeSize;
        return q;
    }

    @Override
    public CarrierQuote quoteSpecial(String indialType) {
        if (!"1300".equals(indialType) && !"1800".equals(indialType)) {
            throw new OtwException("Only 1300 and 1800 numbers can be ordered");
        }
        List<String[]> f = new ArrayList<>();
        f.add(new String[] {"indial_type", indialType});
        return quote(SPECIAL_QUOTE, f, indialType);
    }

    @Override
    public CarrierQuote quoteMobile(String ipndLocation) {
        List<String[]> f = new ArrayList<>();
        f.add(new String[] {"ipnd_location", ipndLocation});
        return quote(MOBILE_QUOTE, f, "mobile");
    }

    /** Step 1 of every order: the quote POST. Free. A quote without a price is refused, so nothing is ever confirmed blind. */
    private CarrierQuote quote(String path, List<String[]> fields, String kind) {
        String page = session.page(path, CallPriority.USER_READ);
        String csrf = OtwForms.csrf(page);
        if (csrf == null) {
            throw new OtwException("csrf_token not found on " + path);
        }
        List<String[]> pairs = new ArrayList<>();
        pairs.add(new String[] {"csrf_token", csrf});
        pairs.addAll(fields);
        OtwSession.Submitted s = session.send(path, pairs, CallPriority.USER_READ);
        OtwForms.Form form = OtwForms.find(s.page, "/voice/ordering/(?:mobile/|special_)?indial_confirm$");
        String text = OtwForms.text(s.page);
        Matcher p = PRICE.matcher(text);
        if (!p.find()) {
            throw new OtwException("The portal's quote had no price");
        }
        CarrierQuote q = new CarrierQuote();
        q.kind = kind;
        q.pricePerMonth = money(p.group(1));
        Matcher su = SETUP.matcher(text);
        q.setupFee = su.find() ? money(su.group(1)) : null;
        q.confirmAction = form.action;
        for (String[] pair : form.pairs()) {
            if (!"csrf_token".equals(pair[0])) {
                q.confirmFields.add(pair);
            }
        }
        return q;
    }

    private static String money(String raw) {
        String t = raw.replace(",", "");
        while (t.endsWith(".")) {
            t = t.substring(0, t.length() - 1);
        }
        return t;
    }

    /**
     * The billable POST. Sent once. A page error means the portal refused (nothing ordered); an expired session means nothing was sent;
     * a transport failure or HTTP error means the outcome is unknown ({@link OutcomeUnknown}).
     */
    @Override
    public CarrierOrderResult confirm(CarrierQuote quote) {
        if (quote.confirmAction == null || !CONFIRM_ACTION.matcher(quote.confirmAction).matches()) {
            throw new OtwException("Refusing to post to an unexpected order address");
        }
        // the token comes from the quote page of the same product: it is one value per session, but a form post uses its own page's copy
        String csrf = OtwForms.csrf(session.page(quote.confirmAction.replaceFirst("_confirm$", ""), CallPriority.USER_WRITE));
        if (csrf == null) {
            throw new OtwException("csrf_token not found; nothing sent");
        }
        List<String[]> pairs = new ArrayList<>();
        pairs.add(new String[] {"csrf_token", csrf});
        pairs.addAll(quote.confirmFields);
        OtwSession.Submitted s;
        try {
            s = session.send(quote.confirmAction, pairs, CallPriority.USER_WRITE);
        } catch (OtwException.SessionExpired e) {
            throw e;
        } catch (OtwException e) {
            if (e.getCause() != null || String.valueOf(e.getMessage()).contains("-> HTTP ")) {
                throw new OutcomeUnknown("The order may have been sent: " + e.getMessage(), e);
            }
            throw e;
        }
        CarrierOrderResult r = new CarrierOrderResult();
        Matcher m = SUCCESS.matcher(OtwForms.text(s.page));
        r.numbers = m.find() ? m.group(1) : null;
        r.pricePerMonth = quote.pricePerMonth;
        r.message = String.join("; ", s.flash.success);
        return r;
    }
}
