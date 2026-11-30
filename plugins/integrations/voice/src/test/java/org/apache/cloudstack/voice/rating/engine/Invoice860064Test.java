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
package org.apache.cloudstack.voice.rating.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.cloudstack.voice.spi.CallToRate;
import org.apache.cloudstack.voice.spi.RatedCall;
import org.junit.Test;

/**
 * Rates every row of OTW invoice 860064 (9,565 calls, 28 Oct to 27 Nov 2026) on both launch offerings. The committed fixture is the invoice with the
 * call ids, SIP users and diverts dropped and the digits of each number after the first six replaced (every field the rules read is intact).
 * Set {@code -Dvoice.rating.invoice.csv=/path/to/original.csv} to run the same assertions on the original export.
 */
public class Invoice860064Test {
    private static List<CallToRate> rows() throws IOException {
        String p = System.getProperty("voice.rating.invoice.csv");
        return p == null || p.isEmpty() ? SeedFixtures.invoice() : SeedFixtures.invoice(Paths.get(p));
    }

    private static final class Table {
        final Map<String, Integer> count = new TreeMap<>();
        final Map<String, BigDecimal> charge = new TreeMap<>();
        final Map<String, BigDecimal> cost = new TreeMap<>();
        final Map<String, Long> seconds = new TreeMap<>();
        BigDecimal total = BigDecimal.ZERO;
    }

    private static Table rate(List<CallToRate> calls, RateCard card, List<RatedCall> out) {
        out.addAll(RatingEngine.rate(calls, SeedFixtures.rules(), c -> card));
        Table t = new Table();
        for (int i = 0; i < calls.size(); i++) {
            RatedCall r = out.get(i);
            t.count.merge(r.category, 1, Integer::sum);
            t.cost.merge(r.category, calls.get(i).costEx, BigDecimal::add);
            t.seconds.merge(r.category, (long) calls.get(i).durationSeconds, Long::sum);
            t.charge.merge(r.category, r.chargeEx == null ? BigDecimal.ZERO : r.chargeEx, BigDecimal::add);
            t.total = t.total.add(r.chargeEx == null ? BigDecimal.ZERO : r.chargeEx);
        }
        return t;
    }

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @Test
    public void everyRowIsCategorisedAndRatedOnBothLaunchOfferings() throws IOException {
        List<CallToRate> calls = rows();
        assertEquals(9565, calls.size());
        List<RatedCall> payg = new java.util.ArrayList<>();
        List<RatedCall> unl = new java.util.ArrayList<>();
        Table tp = rate(calls, SeedFixtures.card(1, "PAYG"), payg);
        Table tu = rate(calls, SeedFixtures.card(2, "Unlimited"), unl);
        StringBuilder report = new StringBuilder("category\tcalls\tseconds\tcost_ex\tpayg_charge_ex\tunlimited_charge_ex\n");
        for (String cat : tp.count.keySet()) {
            report.append(cat).append('\t').append(tp.count.get(cat)).append('\t').append(tp.seconds.get(cat)).append('\t').append(tp.cost.get(cat)).append('\t')
                    .append(tp.charge.get(cat)).append('\t').append(tu.charge.get(cat)).append('\n');
        }
        report.append("TOTAL\t9565\t\t\t").append(tp.total).append('\t').append(tu.total).append('\n');
        Path out = Paths.get("target", "invoice-860064-result.tsv");
        Files.createDirectories(out.getParent());
        Files.write(out, report.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        System.out.println(report);

        for (RatedCall r : payg) {
            assertNotNull(r.category);
            assertTrue("uncategorised row " + r.cdrId, !Categories.UNCATEGORISED.equals(r.category));
            assertNull("rate error on row " + r.cdrId, r.rateError);
        }
        // counts agree with an independent implementation of DESIGN 6.4 (Python over the same CSV) and with the design's evidence table
        assertEquals(Integer.valueOf(591), tp.count.get("excluded"));
        assertEquals(Integer.valueOf(29), tp.count.get("13"));
        assertEquals(Integer.valueOf(522), tp.count.get("1300"));
        assertEquals(Integer.valueOf(49), tp.count.get("1800"));
        assertEquals(Integer.valueOf(107), tp.count.get("international"));
        assertEquals(Integer.valueOf(6471), tp.count.get("mobile"));
        assertEquals(Integer.valueOf(1796), tp.count.get("national"));
        assertNull("no operator call in 31 days", tp.count.get("operator"));
        assertEquals(6, tp.count.size() - 1);

        // markup: international = cost ex GST x 2.0 exactly, on every row and in total
        for (int i = 0; i < calls.size(); i++) {
            if ("international".equals(payg.get(i).category)) {
                assertEquals("row " + (i + 1), calls.get(i).costEx.multiply(d("2")).setScale(6), payg.get(i).chargeEx);
                assertEquals(payg.get(i).chargeEx, unl.get(i).chargeEx);
            }
        }
        assertEquals(tp.cost.get("international").multiply(d("2")).setScale(6), tp.charge.get("international"));
        assertEquals(d("115.491561"), tp.cost.get("international"));
        assertEquals(d("230.983122"), tp.charge.get("international"));

        // OTW's own total: the rows' Price (inc GST) add up to 434.4307, so the cost ex GST is 394.9370, give or take row rounding
        BigDecimal all = BigDecimal.ZERO;
        for (BigDecimal c : tp.cost.values()) {
            all = all.add(c);
        }
        assertTrue(all.toPlainString(), all.subtract(d("394.9370")).abs().compareTo(d("0.01")) < 0);

        // PAYG: every outbound National, Mobile, 13, 1300 call at 0.07/min, 1800 out free, 13/1300/1800 inbound at 0.07/min
        assertEquals(d("164.279508"), tp.charge.get("national"));
        assertEquals(d("596.452514"), tp.charge.get("mobile"));
        assertEquals(d("19.925497"), tp.charge.get("13"));
        assertEquals(d("230.603336"), tp.charge.get("1300"));
        assertEquals(d("3.459165"), tp.charge.get("1800"));
        assertEquals(d("1245.703142").setScale(6), tp.total.setScale(6));

        // Unlimited: the covered outbound categories are free, inbound 1300 / 1800 and international stay charged
        assertEquals(d("0.000000"), tu.charge.get("national"));
        assertEquals(d("0.000000"), tu.charge.get("mobile"));
        assertEquals(d("0.000000"), tu.charge.get("13"));
        assertEquals(d("189.360497"), tu.charge.get("1300"));
        assertEquals(d("3.459165"), tu.charge.get("1800"));
        assertEquals(d("423.802784"), tu.total.setScale(6));
        long planSeconds = 0;
        for (RatedCall r : unl) {
            planSeconds += r.planSeconds;
        }
        long covered = 0;
        for (int i = 0; i < calls.size(); i++) {
            String c = payg.get(i).category;
            if ("outbound".equalsIgnoreCase(calls.get(i).direction) && java.util.Arrays.asList("national", "mobile", "13", "1300", "1800").contains(c)) {
                covered += calls.get(i).durationSeconds;
            }
        }
        assertEquals("Unlimited covers exactly the answered outbound seconds of its five categories", covered, planSeconds);
    }

    @Test
    public void handCheckedRows() throws IOException {
        List<CallToRate> calls = rows();
        List<RatedCall> payg = new java.util.ArrayList<>();
        List<RatedCall> unl = new java.util.ArrayList<>();
        rate(calls, SeedFixtures.card(1, "PAYG"), payg);
        rate(calls, SeedFixtures.card(2, "Unlimited"), unl);
        // data row, expected category, PAYG charge, Unlimited charge
        Object[][] checks = {
            {3, "mobile", "0.053667", "0.000000"},          // Mobile, 46 s:   46 x 0.07 / 60
            {4, "mobile", "0.003500", "0.000000"},          // Mobile, 3 s
            {13, "1300", "0.610167", "0.000000"},           // 13/1300 Number out, 523 s: 523 x 0.07 / 60
            {17, "national", "0.164500", "0.000000"},       // National, 141 s
            {75, "1300", "0.196000", "0.196000"},           // 1300 Inbound, 168 s: inbound is charged on both cards
            {205, "1800", "0.187833", "0.187833"},          // 1800 Inbound (mob), 161 s
            {553, "1800", "0.000000", "0.000000"},          // 1800 Number out, 233 s: free
            {8056, "international", "67.018182", "67.018182"}, // Kosovo Mobile, OTW 36.86 inc GST: 33.509091 ex x 2
            {1, "excluded", "0.000000", "0.000000"},        // unanswered
            {2, "national", "0.000000", "0.000000"},        // inbound from a landline, no rateplan: free
        };
        for (Object[] k : checks) {
            int i = (Integer) k[0] - 1;
            assertEquals("row " + k[0], k[1], payg.get(i).category);
            assertEquals("row " + k[0] + " PAYG", d((String) k[2]), payg.get(i).chargeEx);
            assertEquals("row " + k[0] + " Unlimited", d((String) k[3]), unl.get(i).chargeEx);
        }
    }
}
