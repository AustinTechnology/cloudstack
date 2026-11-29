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
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.voice.carrier.CarrierPort;
import org.apache.cloudstack.voice.carrier.CarrierPorting;
import org.apache.cloudstack.voice.spi.CallPriority;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The OTW porting facet: read-only (D17). The list endpoints return the whole PAF, contact PII included; only the portal's own labels are
 * copied out (id, description, status, type, dates, losing carrier name). The details page gives the status history and the numbers.
 */
public class OtwPorting implements CarrierPorting {
    static final Pattern DATE = Pattern.compile("\\d{4}-\\d\\d-\\d\\d");
    static final Pattern TIME = Pattern.compile("\\d\\d:\\d\\d");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    /** A number or a range as the portal writes them: 611300285562, 0861690000-0861690099, 1300285562. */
    private static final Pattern NUMBER = Pattern.compile("(?<![0-9])((?:61|0)[2378][0-9]{8}|(?:61)?1[38]00[0-9]{6}|(?:61)?13[0-9]{4})(?:\\s*-\\s*((?:61|0)[2378][0-9]{8}|(?:61)?1[38]00[0-9]{6}|(?:61)?13[0-9]{4}))?(?![0-9])");
    private static final Pattern COMPLETED_NOTE = Pattern.compile("Porting process completed:\\s*(.+)$");

    /** A port with what only the OTW list and details pages give: the losing carrier's name, the follow-up date and the status history. */
    public static class Port extends CarrierPort {
        public String losingCarrier;
        public String followupDate;
        /** Newest first: {when 'YYYY-MM-DD HH:MM', status, note}. */
        public List<String[]> history = new ArrayList<>();
    }

    /** Spring factory: one facet per provider session. */
    public static class Factory implements OtwFacetFactories.Porting {
        @Override
        public CarrierPorting create(OtwSession session) {
            return new OtwPorting(session);
        }
    }

    private final OtwSession session;

    public OtwPorting(OtwSession session) {
        this.session = session;
    }

    @Override
    public List<CarrierPort> list(String state) {
        if (!"active".equals(state) && !"inactive".equals(state) && !"completed".equals(state)) {
            throw new OtwException("Unknown port list: " + state);
        }
        JsonNode n = session.getJson("/voice/porting_in/json_" + state + "_list", OtwDataTables.params(OtwDataTables.PORT_COLUMNS, 5, 0, 500), CallPriority.LIST);
        List<CarrierPort> out = new ArrayList<>();
        for (JsonNode r : n.path("results")) {
            out.add(fromList(r));
        }
        return out;
    }

    static Port fromList(JsonNode r) {
        Port p = new Port();
        p.carrierPortId = r.path("id").asText();
        p.description = text(r, "description");
        p.status = text(r, "current_status");
        if (p.status == null) {
            p.status = text(r, "port_status");
        }
        p.portType = text(r, "port_type");
        p.lastUpdated = text(r, "last_updated");
        p.portDate = text(r, "portdate");
        if (p.portDate == null) {
            p.portDate = text(r, "port_date");
        }
        p.followupDate = text(r, "followup_date");
        p.losingCarrier = text(r, "losing_carrier");
        return p;
    }

    private static String text(JsonNode r, String field) {
        JsonNode v = r.get(field);
        return v == null || v.isNull() || v.asText().isEmpty() ? null : v.asText();
    }

    @Override
    public CarrierPort get(String carrierPortId) {
        if (carrierPortId == null || !DIGITS.matcher(carrierPortId).matches()) {
            throw new OtwException("Not a port id");
        }
        String page = session.page("/voice/porting_in/details/" + carrierPortId, CallPriority.USER_READ);
        Port p = new Port();
        p.carrierPortId = carrierPortId;
        p.history = history(page);
        if (!p.history.isEmpty()) {
            p.status = p.history.get(0)[1];
            p.lastUpdated = p.history.get(0)[0];
        }
        p.numbers = numbers(page, p.history);
        return p;
    }

    /** The history as the Python client reads it: the text after "Port Progress" is split on tags, and a date, a time and a status open an entry. */
    static List<String[]> history(String page) {
        List<String[]> out = new ArrayList<>();
        int a = page.indexOf("Port Progress");
        if (a < 0) {
            return out;
        }
        int b = page.indexOf("Access Denied", a);
        String seg = page.substring(a, b > a ? b : page.length());
        List<String> items = new ArrayList<>();
        for (String t : seg.replaceAll("<[^>]+>", "|").split("\\|")) {
            String s = OtwForms.unescape(t).replaceAll("\\s+", " ").trim();
            if (!s.isEmpty() && !"\u00d7".equals(s)) {
                items.add(s);
            }
        }
        int i = 1;
        while (i < items.size() - 2) {
            if (DATE.matcher(items.get(i)).matches() && TIME.matcher(items.get(i + 1)).matches()) {
                String when = items.get(i) + " " + items.get(i + 1);
                String status = items.get(i + 2);
                StringBuilder note = new StringBuilder();
                int j = i + 3;
                while (j < items.size() && !DATE.matcher(items.get(j)).matches()) {
                    note.append(note.length() > 0 ? " " : "").append(items.get(j));
                    j++;
                }
                out.add(new String[] {when, status, note.toString()});
                i = j;
            } else {
                i++;
            }
        }
        return out;
    }

    /**
     * The port's numbers, as the portal writes them, joined by commas. Only two places are read, because the details page also carries the
     * customer's contact numbers: the text between the "Numbers" label and "Uploaded files" (or "Port Progress"), and the portal's own
     * "Porting process completed: ..." note. Null when neither is present; the admin then reads them in the portal.
     */
    static String numbers(String page, List<String[]> history) {
        List<String> found = new ArrayList<>();
        int u = page.indexOf("Uploaded files");
        int stop = u > 0 ? u : page.indexOf("Port Progress");
        int a = stop > 0 ? page.lastIndexOf("Numbers", stop) : -1;
        if (a >= 0) {
            // the label nearest above the files block; a long stretch is another section, not the numbers: skip it rather than risk a contact number
            String block = OtwForms.text(page.substring(a, stop));
            if (block.length() <= 300) {
                collect(block, found);
            }
        }
        if (found.isEmpty()) {
            for (String[] h : history) {
                Matcher m = COMPLETED_NOTE.matcher(h[2]);
                if (m.find()) {
                    collect(m.group(1), found);
                }
            }
        }
        return found.isEmpty() ? null : String.join(",", found);
    }

    private static void collect(String text, List<String> into) {
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            String v = m.group(2) == null ? m.group(1) : m.group(1) + "-" + m.group(2);
            if (!into.contains(v)) {
                into.add(v);
            }
        }
    }
}
