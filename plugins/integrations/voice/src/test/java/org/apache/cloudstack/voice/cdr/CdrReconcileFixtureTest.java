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
package org.apache.cloudstack.voice.cdr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.voice.carrier.CdrRow;
import org.apache.cloudstack.voice.carrier.otw.OtwCdr;
import org.junit.Assume;
import org.junit.Test;

/**
 * The reconciliation test case of DESIGN 6.6: OTW's date export lacked 172 calls of 4 November that invoice 860064 lists. The fixtures are the real
 * 4 November rows (406 on the invoice, 234 in the export) with numbers masked, Call IDs hashed and SIP users renamed.
 */
public class CdrReconcileFixtureTest {
    private static final ZoneId AEST = ZoneId.of("Australia/Brisbane");

    private static List<CdrRow> load(String name) throws IOException {
        try (InputStream in = CdrReconcileFixtureTest.class.getResourceAsStream("/cdr/" + name)) {
            return OtwCdr.parseCdrs(new String(in.readAllBytes(), StandardCharsets.UTF_8), name);
        }
    }

    /** The rows held after the date export ran: known, unbilled, no invoice number (the export never carries one). */
    private static Map<String, CdrImporter.Known> held(List<CdrImporter.Parsed> parsed) {
        Map<String, CdrImporter.Known> m = new HashMap<>();
        long id = 1;
        for (CdrImporter.Parsed p : parsed) {
            CdrImporter.Known k = new CdrImporter.Known();
            k.id = id++;
            k.priceInc = p.priceInc;
            m.put(p.callId + "\u0001" + p.carrierTime, k);
        }
        return m;
    }

    private static BigDecimal total(List<CdrImporter.Parsed> rows) {
        BigDecimal t = BigDecimal.ZERO;
        for (CdrImporter.Parsed p : rows) {
            t = t.add(p.priceInc);
        }
        return t;
    }

    @Test
    public void theInvoiceHas172CallsThatTheExportMissedAndTheyBecomeTrueUps() throws IOException {
        CdrImporter.Stats scratch = new CdrImporter.Stats();
        List<CdrImporter.Parsed> export = CdrImporter.parseBatch(load("nov04_date_export.csv"), AEST, scratch);
        List<CdrImporter.Parsed> invoice = CdrImporter.parseBatch(load("nov04_invoice860064.csv"), AEST, scratch);
        assertEquals(234, export.size());
        assertEquals(406, invoice.size());
        assertEquals(0, scratch.invalid);

        CdrImporter.Stats st = new CdrImporter.Stats();
        CdrImporter.Plan plan = CdrImporter.plan(invoice, held(export), st);
        assertEquals("the 172 calls missing from the date export are inserted", 172, plan.fresh.size());
        assertEquals("every call the export had takes the invoice number", 234, plan.invoiced.size());
        assertEquals("prices are identical in both", 0, plan.repriced.size());
        assertEquals(0, st.priceChanged);

        Instant first = Instant.MAX;
        Instant last = Instant.MIN;
        for (CdrImporter.Parsed p : plan.fresh) {
            first = p.start.isBefore(first) ? p.start : first;
            last = p.start.isAfter(last) ? p.start : last;
        }
        assertEquals("12:35:55 AEST on the 4th", Instant.parse("2026-11-04T02:35:55Z"), first);
        assertEquals("16:57:09 AEST", Instant.parse("2026-11-04T06:57:09Z"), last);
        assertEquals(0, new BigDecimal("4.901").compareTo(total(plan.fresh)));
        assertEquals(0, new BigDecimal("12.012").compareTo(total(invoice)));

        // November already has an applied Halo run, so none of the 172 can go into it: they wait for the next open period
        List<Instant> starts = new java.util.ArrayList<>();
        for (CdrImporter.Parsed p : plan.fresh) {
            starts.add(p.start);
        }
        Instant[] november = {Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z")};
        assertEquals(172, CdrReconciler.countClosed(starts, Collections.singletonList(november)));
        assertEquals("with no applied run they simply bill in the open period", 0, CdrReconciler.countClosed(starts, Collections.<Instant[]>emptyList()));

        // the totals check: the invoice's usage amount agrees with the invoice CSV, and not with the export alone
        assertTrue(CdrReconciler.withinTolerance(new BigDecimal("12.01"), total(invoice)));
        assertFalse(CdrReconciler.withinTolerance(new BigDecimal("12.01"), total(export)));
    }

    @Test
    public void reconcilingTwiceChangesNothingTheSecondTime() throws IOException {
        CdrImporter.Stats scratch = new CdrImporter.Stats();
        List<CdrImporter.Parsed> invoice = CdrImporter.parseBatch(load("nov04_invoice860064.csv"), AEST, scratch);
        Map<String, CdrImporter.Known> after = held(invoice);
        for (CdrImporter.Known k : after.values()) {
            k.invoiceNumber = "860064";
        }
        CdrImporter.Stats st = new CdrImporter.Stats();
        CdrImporter.Plan plan = CdrImporter.plan(invoice, after, st);
        assertEquals(0, plan.fresh.size());
        assertEquals(0, plan.invoiced.size());
        assertEquals(406, st.unchanged);
    }

    /** With {@code -Dvoice.realcdr=<dir>} (holding csv_inv860064.csv and cdr_2026-10-28_2026-11-28.csv) the same check runs on the full, unredacted cycle. */
    @Test
    public void theFullCycleShowsTheSameGapOnTheFourth() throws IOException {
        String dir = System.getProperty("voice.realcdr");
        Assume.assumeTrue(dir != null);
        CdrImporter.Stats scratch = new CdrImporter.Stats();
        List<CdrImporter.Parsed> export = CdrImporter.parseBatch(OtwCdr.parseCdrs(Files.readString(Paths.get(dir, "cdr_2026-10-28_2026-11-28.csv")), "export"), AEST, scratch);
        List<CdrImporter.Parsed> invoice = CdrImporter.parseBatch(OtwCdr.parseCdrs(Files.readString(Paths.get(dir, "csv_inv860064.csv")), "invoice"), AEST, scratch);
        CdrImporter.Plan plan = CdrImporter.plan(invoice, held(export), new CdrImporter.Stats());
        assertEquals(9565, invoice.size());
        assertEquals(172, plan.fresh.size());
        for (CdrImporter.Parsed p : plan.fresh) {
            assertEquals("2026-11-04", p.carrierTime.substring(0, 10));
        }
    }
}
