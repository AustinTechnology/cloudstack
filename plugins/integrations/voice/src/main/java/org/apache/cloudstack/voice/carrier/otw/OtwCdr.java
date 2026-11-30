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

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.apache.cloudstack.voice.carrier.CarrierCdr;
import org.apache.cloudstack.voice.carrier.CdrRow;
import org.apache.cloudstack.voice.spi.CallPriority;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The CDR facet of the OTW driver (DESIGN 2.3, 6.2, 6.6). CSV downloads only: the DataTables view {@code cdrs_json} is broken (no CSRF token) and carries
 * no Call ID. Errors arrive as HTTP 200 HTML, which {@link OtwSession#getBytes} refuses; this class adds the limits the portal enforces (a date
 * range of at most 31 days, starting no more than 58 days back) and refuses a body that is not a CDR CSV, so an empty or odd answer is never taken
 * as "no calls".
 */
public class OtwCdr implements CarrierCdr {
    public static final String HEADER = "Call ID,Date Time,Source,Destination,Duration,State,Direction,Rateplan,Price,InvoiceNumber,SipAuthUser,DivertReason";
    /** The portal refuses a range whose end is more than 31 days after its start. */
    public static final int MAX_RANGE_DAYS = 31;
    /** The portal refuses a start more than 58 days back (59 was refused live). The importer stays at 55. */
    public static final int MAX_HISTORY_DAYS = 58;

    private final OtwSession session;
    private final Supplier<LocalDate> carrierToday;

    public OtwCdr(OtwSession session, Supplier<LocalDate> carrierToday) {
        this.session = session;
        this.carrierToday = carrierToday;
    }

    /** Wiring for {@code spring-voice-cdr-context.xml}; the carrier date is Australia/Brisbane (AEST, fixed UTC+10), where OTW's clock runs. */
    public static class Factory implements OtwFacetFactories.Cdr {
        @Override
        public CarrierCdr create(OtwSession s) {
            return new OtwCdr(s, () -> LocalDate.now(ZoneId.of("Australia/Brisbane")));
        }
    }

    @Override
    public List<CdrRow> export(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("CDR export: the end date is before the start date (OTW returns an arbitrary subset)");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_RANGE_DAYS) {
            throw new IllegalArgumentException("CDR export: at most " + MAX_RANGE_DAYS + " days per request");
        }
        if (ChronoUnit.DAYS.between(from, carrierToday.get()) > MAX_HISTORY_DAYS) {
            throw new IllegalArgumentException("CDR export: OTW only exports CDRs from the last " + MAX_HISTORY_DAYS + " days");
        }
        return cdrs("/voice/reports/download_cdrs/" + from + "/" + to);
    }

    @Override
    public List<CdrRow> uninvoiced() {
        return cdrs("/voice/billing/download_uninvoiced_cdrs");
    }

    @Override
    public List<CdrRow> invoiceCdrs(String invoiceNumber) {
        if (invoiceNumber == null || !invoiceNumber.matches("[A-Za-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("CDR invoice: bad invoice number");
        }
        return cdrs("/voice/billing/invoice_cdrs/" + invoiceNumber);
    }

    @Override
    public List<Map<String, String>> statement() {
        byte[] body = session.getBytes("/voice/billing/csv_statement", "text/csv,*/*", CallPriority.LIST);
        List<List<String>> rows = Csv.parse(new String(body, StandardCharsets.UTF_8));
        if (rows.isEmpty() || !rows.get(0).contains("reference")) {
            throw new OtwException("csv_statement: not a statement CSV");
        }
        List<String> head = rows.get(0);
        List<Map<String, String>> out = new ArrayList<>();
        for (List<String> r : rows.subList(1, rows.size())) {
            Map<String, String> m = new LinkedHashMap<>();
            for (int i = 0; i < head.size(); i++) {
                m.put(head.get(i).trim().toLowerCase(), i < r.size() ? r.get(i).trim() : "");
            }
            out.add(m);
        }
        return out;
    }

    @Override
    public List<Map<String, Object>> recurring() {
        // a DataTables endpoint: without draw/start/length it answers the count and an empty results array (seen live 30 Nov 2026)
        List<Map<String, Object>> out = new ArrayList<>();
        int start = 0;
        while (true) {
            List<String[]> q = new ArrayList<>();
            q.add(new String[] {"draw", "1"});
            q.add(new String[] {"start", String.valueOf(start)});
            q.add(new String[] {"length", "500"});
            JsonNode n = session.getJson("/voice/billing/json_recurring", q, CallPriority.LIST);
            JsonNode results = n.isArray() ? n : n.get("results");
            int got = 0;
            if (results != null) {
                for (JsonNode r : results) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    r.fields().forEachRemaining(e -> m.put(e.getKey(), e.getValue().isNumber() ? e.getValue().decimalValue() : e.getValue().asText(null)));
                    out.add(m);
                    got++;
                }
            }
            int total = n.isArray() ? got : n.path("recordsTotal").asInt(got);
            start += got;
            if (got == 0 || start >= total || n.isArray()) {
                break;
            }
        }
        return out;
    }

    private List<CdrRow> cdrs(String path) {
        byte[] body = session.getBytes(path, "text/csv,*/*", CallPriority.LIST);
        return parseCdrs(new String(body, StandardCharsets.UTF_8), path);
    }

    /** Parses a CDR CSV. A body whose first line is not the CDR header is refused rather than read as an empty period. */
    public static List<CdrRow> parseCdrs(String csv, String what) {
        List<List<String>> rows = Csv.parse(csv);
        if (rows.isEmpty() || !String.join(",", rows.get(0)).trim().equals(HEADER)) {
            throw new OtwException(what + ": the answer is not a CDR CSV");
        }
        List<CdrRow> out = new ArrayList<>(rows.size());
        for (List<String> r : rows.subList(1, rows.size())) {
            if (r.size() < 2 || r.get(0).isEmpty()) {
                continue;
            }
            CdrRow c = new CdrRow();
            c.callId = at(r, 0);
            c.dateTime = at(r, 1);
            c.source = at(r, 2);
            c.destination = at(r, 3);
            c.duration = at(r, 4);
            c.state = at(r, 5);
            c.direction = at(r, 6);
            c.rateplan = at(r, 7);
            c.price = at(r, 8);
            c.invoiceNumber = at(r, 9);
            c.sipAuthUser = at(r, 10);
            c.divertReason = at(r, 11);
            out.add(c);
        }
        return out;
    }

    private static String at(List<String> r, int i) {
        return i < r.size() ? r.get(i) : "";
    }

    /** RFC 4180: quoted fields with doubled quotes and embedded commas or line breaks; CRLF or LF; a leading BOM is dropped. */
    static final class Csv {
        private Csv() {
        }

        static List<List<String>> parse(String text) {
            List<List<String>> rows = new ArrayList<>();
            if (text == null || text.isEmpty()) {
                return rows;
            }
            int i = text.charAt(0) == '\uFEFF' ? 1 : 0;
            int n = text.length();
            List<String> row = new ArrayList<>();
            StringBuilder f = new StringBuilder();
            boolean quoted = false;
            boolean any = false;
            while (i < n) {
                char c = text.charAt(i);
                if (quoted) {
                    if (c == '"') {
                        if (i + 1 < n && text.charAt(i + 1) == '"') {
                            f.append('"');
                            i++;
                        } else {
                            quoted = false;
                        }
                    } else {
                        f.append(c);
                    }
                } else if (c == '"' && f.length() == 0) {
                    quoted = true;
                    any = true;
                } else if (c == ',') {
                    row.add(f.toString());
                    f.setLength(0);
                    any = true;
                } else if (c == '\n' || c == '\r') {
                    if (c == '\r' && i + 1 < n && text.charAt(i + 1) == '\n') {
                        i++;
                    }
                    if (any || f.length() > 0) {
                        row.add(f.toString());
                        rows.add(row);
                    }
                    row = new ArrayList<>();
                    f.setLength(0);
                    any = false;
                } else {
                    f.append(c);
                    any = true;
                }
                i++;
            }
            if (any || f.length() > 0) {
                row.add(f.toString());
                rows.add(row);
            }
            return rows;
        }
    }
}
