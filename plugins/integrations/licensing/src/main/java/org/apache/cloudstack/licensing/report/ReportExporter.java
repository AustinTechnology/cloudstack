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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.cloudstack.licensing.report.ReportBuilder.Line;
import org.apache.cloudstack.licensing.report.ReportBuilder.Note;

/**
 * The CSV bundle of DESIGN 8.4 (Q3 default): {@code summary.csv}, {@code customers.csv}, {@code exceptions.csv}, {@code exemptions.csv} and a
 * {@code README.txt} that states the period. Pure and deterministic (fixed entry times, fixed order), so the same lines give the same bytes. A final
 * report stores the bytes it exported, so its hash never depends on the JDK's deflater.
 */
public final class ReportExporter {
    private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(1980, 1, 1, 0, 0);
    private static final String EOL = "\r\n";

    public static final class Header {
        public final String periodKey;
        public final LocalDate from;
        public final LocalDate toExclusive;
        public final String state;
        public final Instant generated;

        public Header(String periodKey, LocalDate from, LocalDate toExclusive, String state, Instant generated) {
            this.periodKey = periodKey;
            this.from = from;
            this.toExclusive = toExclusive;
            this.state = state;
            this.generated = generated;
        }
    }

    private ReportExporter() {
    }

    public static byte[] zip(Header h, List<Line> lines, List<Note> exceptions) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream(); ZipOutputStream z = new ZipOutputStream(bytes)) {
            put(z, "README.txt", readme(h));
            put(z, "summary.csv", summary(h, lines));
            put(z, "customers.csv", customers(lines));
            put(z, "exceptions.csv", exceptions(exceptions));
            put(z, "exemptions.csv", exemptions(lines));
            z.finish();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot build the report bundle: " + e.getMessage(), e);
        }
    }

    public static String sha256(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder b = new StringBuilder();
            for (byte x : d) {
                b.append(String.format("%02x", x));
            }
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void put(ZipOutputStream z, String name, String content) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTimeLocal(ENTRY_TIME);
        z.putNextEntry(e);
        z.write(content.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }

    static String readme(Header h) {
        LocalDate last = h.toExclusive.minusDays(1);
        return "Austin Technology SPLA usage report" + EOL
                + "Period " + h.periodKey + ": 00:00 GMT " + h.from + " to 00:00 GMT " + h.toExclusive + " (days " + h.from + " to " + last + " GMT)." + EOL
                + "The usage period is a GMT calendar month, 08:00 AWST on the first to 08:00 AWST on the next first. SPLA's reporting month is the calendar month;"
                + " the 8-hour offset is accepted." + EOL
                + "State: " + h.state + (h.generated == null ? "" : ", generated " + h.generated) + EOL
                + "summary.csv: one row per reportable product (customer lines, internal lines, host cores in the total and adjustments)." + EOL
                + "customers.csv: the lines behind each quantity, by Halo client; internal, host and adjustment lines are marked in Section." + EOL
                + "exceptions.csv: unknown OS or cores, stale counts, gaps and desktop OS found while counting." + EOL
                + "exemptions.csv: every exemption that applied in the period, with its evidence. Exemptions are not counted." + EOL;
    }

    static String summary(Header h, List<Line> lines) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"Part number", "Product", "Unit", "Quantity", "Period"});
        for (Line l : lines) {
            if (ReportBuilder.TOTAL.equals(l.section)) {
                rows.add(new String[] {text(l.partNumber), text(l.productName), text(l.unit), ReportBuilder.plain(l.quantity), h.periodKey});
            }
        }
        return csv(rows);
    }

    static String customers(List<Line> lines) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"Halo client id", "Customer", "Product", "Quantity", "VMs", "Section", "Note"});
        for (Line l : lines) {
            if (ReportBuilder.TOTAL.equals(l.section) || ReportBuilder.EXEMPT.equals(l.section)) {
                continue;
            }
            String note = ReportBuilder.ADJUSTMENT.equals(l.section) ? "adjusts " + l.adjustsPeriod + ": " + l.basisNote : l.basisNote;
            rows.add(new String[] {l.haloClientId == null ? "" : String.valueOf(l.haloClientId), text(l.clientName), text(l.productKey), ReportBuilder.plain(l.quantity),
                String.valueOf(l.vmCount), l.section, text(note)});
        }
        return csv(rows);
    }

    static String exceptions(List<Note> notes) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"Product", "Subject", "Code", "Detail"});
        for (Note n : notes) {
            rows.add(new String[] {text(n.productKey), text(n.subject), text(n.code), text(n.detail)});
        }
        return csv(rows);
    }

    static String exemptions(List<Line> lines) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"Product", "Applies to", "Reason and effect", "Evidence"});
        for (Line l : lines) {
            if (ReportBuilder.EXEMPT.equals(l.section)) {
                rows.add(new String[] {text(l.productKey), text(l.clientName), text(l.basisNote), text(l.detail)});
            }
        }
        return csv(rows);
    }

    /** Text cells starting with a formula character are prefixed with an apostrophe so a spreadsheet never runs a customer name. */
    static String text(String s) {
        if (s == null) {
            return "";
        }
        char c = s.isEmpty() ? ' ' : s.charAt(0);
        return c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r' ? "'" + s : s;
    }

    static String csv(List<String[]> rows) {
        StringBuilder b = new StringBuilder();
        for (String[] r : rows) {
            for (int i = 0; i < r.length; i++) {
                if (i > 0) {
                    b.append(',');
                }
                b.append(cell(r[i]));
            }
            b.append(EOL);
        }
        return b.toString();
    }

    private static String cell(String v) {
        if (v == null) {
            return "";
        }
        if (v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) {
            return '"' + v.replace("\"", "\"\"") + '"';
        }
        return v;
    }
}
