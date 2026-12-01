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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import org.apache.cloudstack.voice.carrier.CdrRow;
import org.junit.Test;

/** The CDR facet over scripted portal answers: the CSV paths, the portal's limits, HTML-as-200 errors, gzip without Content-Encoding. */
public class OtwCdrTest {
    private static final OtwSession.Budget NO_BUDGET = p -> { };
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    private static OtwCdr cdr(FakeOtwTransport t) {
        OtwSession.Config c = new OtwSession.Config();
        c.username = "svc-user";
        c.password = "s3cret-pw";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        return new OtwCdr(new OtwSession(c, t, NO_BUDGET), () -> TODAY);
    }

    private static FakeOtwTransport.Seen seenPath(FakeOtwTransport t, String path) {
        return t.last("GET", path);
    }

    private static OtwTransport.Response csv(String body) {
        return new OtwTransport.Response(200, "/x", "text/csv", body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void exportAsksForTheCsvPathAndParsesEveryColumn() {
        String body = FakeOtwTransport.resource("cdrs_sample.csv");
        FakeOtwTransport t = new FakeOtwTransport().loginOk().on("GET", "/voice/reports/download_cdrs/2026-11-28/2026-11-30", csv(body));
        List<CdrRow> rows = cdr(t).export(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 30));
        assertEquals(12, rows.size());
        CdrRow mobile = rows.get(1);
        assertEquals("pur9GgNM-redacted", mobile.callId);
        assertEquals("2026-11-27 09:11:37", mobile.dateTime);
        assertEquals("outbound", mobile.direction);
        assertEquals("Mobile", mobile.rateplan);
        assertEquals("0.054", mobile.price);
        assertEquals("58352", mobile.sipAuthUser);
        assertEquals("<sip:********483@216.239.32.1>;reason=deflection", rows.get(3 - 1).divertReason);
        assertEquals("text/csv,*/*", seenPath(t, "/voice/reports/download_cdrs/2026-11-28/2026-11-30").headers.get("Accept"));
    }

    @Test
    public void theDocumentedLimitsAreCheckedBeforeAnyRequestIsSent() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk();
        OtwCdr c = cdr(t);
        try {
            c.export(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 2));
            fail("32 days apart");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("at most 31 days"));
        }
        try {
            c.export(LocalDate.of(2026, 9, 30), LocalDate.of(2026, 10, 2));
            fail("61 days back");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("last 58 days"));
        }
        try {
            c.export(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 29));
            fail("reversed");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("before the start"));
        }
        assertEquals("nothing was sent", 0, t.seen.size());
        // 31 days apart and 58 days back are both allowed
        FakeOtwTransport ok = new FakeOtwTransport().loginOk().on("GET", "/voice/reports/download_cdrs/2026-10-03/2026-11-03", csv(OtwCdr.HEADER + "\r\n"));
        assertEquals(0, cdr(ok).export(LocalDate.of(2026, 10, 3), LocalDate.of(2026, 11, 3)).size());
    }

    @Test
    public void anErrorPageServedWithStatus200IsAnErrorNotAnEmptyPeriod() {
        FakeOtwTransport t = new FakeOtwTransport().loginOk().on("GET", "/voice/reports/download_cdrs/2026-11-28/2026-11-30",
                FakeOtwTransport.html("/voice/reports", FakeOtwTransport.resource("html_error.html")));
        try {
            cdr(t).export(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 30));
            fail();
        } catch (OtwException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not a download"));
        }
        // a CSV-typed answer that is not a CDR CSV (including an empty one) is refused as well
        for (String bad : new String[] {"", "<html>nothing</html>x", "id,name\r\n1,2\r\n"}) {
            FakeOtwTransport b = new FakeOtwTransport().loginOk().on("GET", "/voice/billing/download_uninvoiced_cdrs", csv(bad));
            try {
                cdr(b).uninvoiced();
                fail("accepted: " + bad);
            } catch (OtwException e) {
                assertTrue(e.getMessage(), e.getMessage().length() > 0);
            }
        }
    }

    @Test
    public void theInvoiceCsvIsInflatedWithoutAContentEncodingAndCarriesTheInvoiceNumber() throws Exception {
        String body = OtwCdr.HEADER + "\r\nabc,2026-11-04 12:35:55,61400111222,61862884915,44,ANSWERED,inbound,,0.00,860064,,\r\n";
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        try (GZIPOutputStream o = new GZIPOutputStream(gz)) {
            o.write(body.getBytes(StandardCharsets.UTF_8));
        }
        FakeOtwTransport t = new FakeOtwTransport().loginOk().on("GET", "/voice/billing/invoice_cdrs/860064", new OtwTransport.Response(200, "/x", "text/csv", gz.toByteArray()));
        List<CdrRow> rows = cdr(t).invoiceCdrs("860064");
        assertEquals(1, rows.size());
        assertEquals("860064", rows.get(0).invoiceNumber);
        try {
            cdr(t).invoiceCdrs("../etc/passwd");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("bad invoice number"));
        }
    }

    @Test
    public void quotedFieldsAndCrLfParseAsRfc4180() {
        List<CdrRow> rows = OtwCdr.parseCdrs(OtwCdr.HEADER + "\r\nid1,2026-12-01 10:00:00,6140,6141,5,ANSWERED,outbound,\"Kosovo, Mobile\",0.5,,u1,\"<sip:6188@1.2.3.4>\"\"x\"\"\"\r\n\r\nid2,2026-12-01 10:00:01,1,2,0,UNANSWERED,inbound,,0,,,\r\n", "t");
        assertEquals(2, rows.size());
        assertEquals("Kosovo, Mobile", rows.get(0).rateplan);
        assertEquals("<sip:6188@1.2.3.4>\"x\"", rows.get(0).divertReason);
        assertEquals("", rows.get(1).divertReason);
    }

    @Test
    public void statementAndRecurringChargesAreRead() {
        String st = "date,type,detail,reference,debit,credit,total\r\n2026-11-28,invoice,,860064,-908.31,,-908.31\r\n2026-11-20,payment,,P1,,500.00,0\r\n";
        String rec = "{\"results\":[{\"description\":\"1 DID\",\"qty\":73,\"item_price_inc\":0.22,\"value\":16.06},{\"description\":\"1300 Number\",\"qty\":3,\"item_price_inc\":10,\"value\":\"30.00\"}]}";
        FakeOtwTransport t = new FakeOtwTransport().loginOk().on("GET", "/voice/billing/csv_statement", csv(st)).on("GET", "/voice/billing/json_recurring", FakeOtwTransport.json(rec));
        OtwCdr c = cdr(t);
        List<Map<String, String>> s = c.statement();
        assertEquals(2, s.size());
        assertEquals("invoice", s.get(0).get("type"));
        assertEquals("860064", s.get(0).get("reference"));
        assertEquals("-908.31", s.get(0).get("debit")); // the live statement shows what is owed as a negative debit
        List<Map<String, Object>> r = c.recurring();
        assertEquals(2, r.size());
        assertEquals("1 DID", r.get(0).get("description"));
        assertEquals("30.00", String.valueOf(r.get(1).get("value")));
    }
}
