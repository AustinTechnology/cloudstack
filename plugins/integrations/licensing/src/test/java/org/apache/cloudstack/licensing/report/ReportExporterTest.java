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
package org.apache.cloudstack.licensing.report;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.cloudstack.licensing.report.ReportBuilder.Line;
import org.apache.cloudstack.licensing.report.ReportBuilder.Note;
import org.junit.Test;

public class ReportExporterTest {
    private static Line line(String section, String key, String client, Long clientId, String qty, int vms, String note) {
        Line l = new Line();
        l.section = section;
        l.productKey = key;
        l.productName = key + " name";
        l.partNumber = "PN-1";
        l.unit = "core";
        l.clientName = client;
        l.haloClientId = clientId;
        l.quantity = new BigDecimal(qty);
        l.vmCount = vms;
        l.basisNote = note;
        return l;
    }

    private static List<Line> lines() {
        List<Line> l = new ArrayList<>();
        l.add(line(ReportBuilder.TOTAL, "win.vm.core2", "Austin (all customers)", null, "40", 5, "any_day basis"));
        l.add(line(ReportBuilder.CUSTOMER, "win.vm.core2", "Acme, \"The\" Pty Ltd", 501L, "24", 3, "any_day basis"));
        l.add(line(ReportBuilder.CUSTOMER, "win.vm.core2", "=HYPERLINK(\"x\")", null, "6", 1, null));
        Line adj = line(ReportBuilder.ADJUSTMENT, "win.vm.core2", "Acme", 501L, "-4", 0, "late BYOL proof");
        adj.adjustsPeriod = "halo:2026-10";
        l.add(adj);
        Line ex = line(ReportBuilder.EXEMPT, "win.vm.core2", "VM gc-sql01", null, "0", 0, "byol_lm (not reported), not billed");
        ex.detail = "vm scope, from 2026-11-15; agreement EA-1";
        l.add(ex);
        return l;
    }

    private static Map<String, String> unzip(byte[] zip) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                out.put(e.getName(), new String(z.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    private static ReportExporter.Header header(String state) {
        return new ReportExporter.Header("halo:2026-11", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-12-01"), state, Instant.parse("2026-12-02T01:00:00Z"));
    }

    @Test
    public void bundleHasTheFiveEntriesWithTheDesignColumns() throws IOException {
        Map<String, String> files = unzip(ReportExporter.zip(header("final"), lines(), Arrays.asList(new Note("win.vm.core2", "acme", "unknown_os", null))));
        assertEquals(Arrays.asList("README.txt", "summary.csv", "customers.csv", "exceptions.csv", "exemptions.csv"), new ArrayList<>(files.keySet()));
        assertTrue(files.get("README.txt").contains("00:00 GMT 2026-11-01 to 00:00 GMT 2026-12-01"));
        assertTrue(files.get("README.txt").contains("8-hour offset"));
        assertEquals("Part number,Product,Unit,Quantity,Period\r\nPN-1,win.vm.core2 name,core,40,halo:2026-11\r\n", files.get("summary.csv"));
        String customers = files.get("customers.csv");
        assertTrue(customers.startsWith("Halo client id,Customer,Product,Quantity,VMs,Section,Note\r\n"));
        // quoting, the unmapped customer has no client id, a formula-looking name is defused, an adjustment shows what it corrects, a negative quantity stays numeric
        assertTrue(customers, customers.contains("501,\"Acme, \"\"The\"\" Pty Ltd\",win.vm.core2,24,3,customer,any_day basis"));
        assertTrue(customers, customers.contains(",\"'=HYPERLINK(\"\"x\"\")\",win.vm.core2,6,1,customer,"));
        assertTrue(customers, customers.contains("501,Acme,win.vm.core2,-4,0,adjustment,adjusts halo:2026-10: late BYOL proof"));
        assertEquals("Product,Subject,Code,Detail\r\nwin.vm.core2,acme,unknown_os,\r\n", files.get("exceptions.csv"));
        assertTrue(files.get("exemptions.csv").contains("win.vm.core2,VM gc-sql01,\"byol_lm (not reported), not billed\",\"vm scope, from 2026-11-15; agreement EA-1\""));
    }

    @Test
    public void sameLinesGiveTheSameBytesAndTheSameHash() {
        byte[] a = ReportExporter.zip(header("final"), lines(), new ArrayList<>());
        byte[] b = ReportExporter.zip(header("final"), lines(), new ArrayList<>());
        assertArrayEquals(a, b);
        assertEquals(ReportExporter.sha256(a), ReportExporter.sha256(b));
        assertEquals(64, ReportExporter.sha256(a).length());
        // a different quantity is a different hash
        List<Line> changed = lines();
        changed.get(0).quantity = new BigDecimal("41");
        assertTrue(!ReportExporter.sha256(a).equals(ReportExporter.sha256(ReportExporter.zip(header("final"), changed, new ArrayList<>()))));
    }
}
