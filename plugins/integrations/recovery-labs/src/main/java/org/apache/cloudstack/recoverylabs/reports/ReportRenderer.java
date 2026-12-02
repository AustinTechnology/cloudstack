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
package org.apache.cloudstack.recoverylabs.reports;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.recoverylabs.reports.ReportData.Artefact;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Check;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Monthly;
import org.apache.cloudstack.recoverylabs.reports.ReportData.NeverVerified;
import org.apache.cloudstack.recoverylabs.reports.ReportData.OpenFailure;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Run;
import org.apache.cloudstack.recoverylabs.reports.ReportData.VerifiedVm;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Vm;

/**
 * Renders the run and monthly reports as one self-contained HTML page with a print stylesheet (DESIGN 8.1, 8.2; the PDF of P9 is the browser's print).
 * The stored page names evidence only as {@code rl-evidence:<id>} links: nothing is embedded and no artefact is pinned. {@link #resolveLinks} swaps
 * them for short-lived URLs when the report is shown, so the stored bytes (and their hash) never change.
 */
public final class ReportRenderer {
    public static final ZoneId AWST = ZoneId.of("Australia/Perth");
    public static final String EVIDENCE_LINK = "rl-evidence:";
    static final String PRODUCT = "Austin Cloud";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'AWST'").withZone(AWST);
    private static final Pattern LINK = Pattern.compile("(href|src)=\"" + EVIDENCE_LINK + "([^\"]*)\"");

    private static final String CSS = "body{font-family:Arial,Helvetica,sans-serif;font-size:13px;color:#222;margin:24px}"
            + "h1{font-size:22px;margin:0 0 4px}h2{font-size:16px;margin:24px 0 6px;border-bottom:1px solid #ccc;padding-bottom:3px}h3{font-size:14px;margin:12px 0 4px}"
            + "table{border-collapse:collapse;width:100%;margin:6px 0}th,td{border:1px solid #ccc;padding:4px 6px;text-align:left;vertical-align:top;font-size:12px}"
            + "th{background:#f0f0f0}table.meta th{width:200px}.ok{color:#237804;font-weight:bold}.bad{color:#cf1322;font-weight:bold}.warn{color:#ad6800;font-weight:bold}"
            + ".mono{font-family:Consolas,Menlo,monospace;font-size:11px;word-break:break-all}.shot{max-width:240px;max-height:160px;border:1px solid #999}"
            + ".vm{page-break-inside:avoid}.muted{color:#666}footer{margin-top:28px;border-top:1px solid #999;padding-top:8px;font-size:11px}"
            + "@media print{body{margin:0}a{color:#000;text-decoration:none}}";

    private ReportRenderer() {
    }

    // ---------------------------------------------------------------- helpers

    public static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&':
                    b.append("&amp;");
                    break;
                case '<':
                    b.append("&lt;");
                    break;
                case '>':
                    b.append("&gt;");
                    break;
                case '"':
                    b.append("&quot;");
                    break;
                case '\'':
                    b.append("&#39;");
                    break;
                default:
                    b.append(c);
            }
        }
        return b.toString();
    }

    public static String time(Instant t) {
        return t == null ? "" : TIME.format(t);
    }

    /** {@code 3 h 05 min}, {@code 12 min 03 s} or {@code 45 s}. */
    public static String age(Long sec) {
        if (sec == null) {
            return "";
        }
        long s = Math.max(sec, 0);
        if (s >= 3600) {
            return (s / 3600) + " h " + String.format("%02d", (s % 3600) / 60) + " min";
        }
        if (s >= 60) {
            return (s / 60) + " min " + String.format("%02d", s % 60) + " s";
        }
        return s + " s";
    }

    public static String size(long bytes) {
        if (bytes >= 1048576) {
            return String.format("%.1f MiB", bytes / 1048576.0);
        }
        if (bytes >= 1024) {
            return String.format("%.1f KiB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    static String link(String id) {
        return EVIDENCE_LINK + URLEncoder.encode(id, StandardCharsets.UTF_8);
    }

    /** The ids of every evidence link in a stored report. */
    public static java.util.Set<String> evidenceIds(String html) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        Matcher m = LINK.matcher(html);
        while (m.find()) {
            out.add(URLDecoder.decode(m.group(2), StandardCharsets.UTF_8));
        }
        return out;
    }

    /** Replaces each {@code rl-evidence:<id>} link by {@code urlFor(id)}, or by {@code #} when there is none. Pure: the stored page is not changed. */
    public static String resolveLinks(String html, Function<String, String> urlFor) {
        Matcher m = LINK.matcher(html);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String url = urlFor.apply(URLDecoder.decode(m.group(2), StandardCharsets.UTF_8));
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(1) + "=\"" + (url == null ? "#" : esc(url)) + "\""));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String cls(String result) {
        if ("Verified".equals(result)) {
            return "ok";
        }
        if ("Verified with warnings".equals(result) || "Cancelled".equals(result)) {
            return "warn";
        }
        return "bad";
    }

    private static void head(StringBuilder b, String title) {
        b.append("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><title>").append(esc(title)).append("</title><style>").append(CSS)
                .append("</style></head><body>\n");
    }

    private static void row(StringBuilder b, String k, String v) {
        b.append("<tr><th>").append(esc(k)).append("</th><td>").append(v).append("</td></tr>\n");
    }

    // ---------------------------------------------------------------- run report

    public static String run(Run r) {
        StringBuilder b = new StringBuilder(8192);
        head(b, PRODUCT + " backup verification report: " + r.job);
        b.append("<h1>Backup verification report</h1>\n<div class=\"muted\">").append(PRODUCT).append(" Recovery Labs</div>\n");
        b.append("<table class=\"meta\">\n");
        row(b, "Customer", esc(r.customer));
        row(b, "Verification job", esc(r.job));
        row(b, "Lab", esc(r.lab));
        row(b, "Trigger", esc(r.trigger));
        row(b, "Started", esc(time(r.started != null ? r.started : r.queued)));
        row(b, "Ended", esc(time(r.ended)));
        if (r.started != null && r.ended != null) {
            row(b, "Duration", esc(age(Duration.between(r.started, r.ended).getSeconds())));
        }
        row(b, "Result", "<span class=\"" + cls(r.result) + "\">" + esc(r.result) + "</span>");
        if (r.message != null && !r.message.isEmpty()) {
            row(b, "Note", esc(r.message));
        }
        if (!r.teardownComplete) {
            row(b, "Clean-up", "<span class=\"bad\">Teardown did not finish: an administrator has been asked to remove what is left.</span>");
        }
        b.append("</table>\n");
        for (Vm v : r.vms) {
            vm(b, v);
        }
        b.append("<footer>\n<table class=\"meta\">\n");
        row(b, "Run", "<span class=\"mono\">" + esc(r.uuid) + "</span>");
        row(b, "Evidence manifest SHA-256", "<span class=\"mono\">" + esc(r.manifestSha256 == null ? "not recorded (no evidence was stored)" : r.manifestSha256) + "</span>");
        row(b, "Worker package SHA-256", "<span class=\"mono\">" + esc(r.workerPyzSha256 == null ? "not recorded" : r.workerPyzSha256) + "</span>");
        row(b, "Report generated", esc(time(r.generated)));
        b.append("</table>\n<div class=\"muted\">The report names evidence by key and hash. Each artefact can be checked against its SHA-256 while the evidence is retained.</div>\n</footer>\n</body></html>\n");
        return b.toString();
    }

    private static void vm(StringBuilder b, Vm v) {
        boolean good = "HEALTHY".equals(v.state);
        b.append("<div class=\"vm\">\n<h2>").append(esc(v.name)).append(" <span class=\"").append(good ? "ok" : "bad").append("\">").append(esc(v.state)).append("</span></h2>\n");
        b.append("<table class=\"meta\">\n");
        row(b, "Restore point", v.restorePointTime == null ? "none" : esc(time(v.restorePointTime)));
        row(b, "Restore point age at the run (RPO)", v.rpoAgeSec == null ? "" : esc(age(v.rpoAgeSec)));
        row(b, "Boot to healthy", v.bootSeconds == null ? "" : esc(age(v.bootSeconds.longValue())));
        row(b, "Required", v.required ? "yes (boot group " + v.bootGroup + ")" : "no (boot group " + v.bootGroup + ")");
        b.append("</table>\n");
        if (v.error != null && !v.error.isEmpty()) {
            b.append("<div class=\"bad\">").append(esc(v.error)).append("</div>\n");
        }
        if (v.warnings != null && !v.warnings.isEmpty()) {
            b.append("<div class=\"warn\">").append(esc(v.warnings)).append("</div>\n");
        }
        if (!v.checks.isEmpty()) {
            b.append("<h3>Checks</h3>\n<table><tr><th>Check</th><th>Required</th><th>Outcome</th><th>Time</th><th>Detail</th></tr>\n");
            for (Check c : v.checks) {
                String outcome = !c.ran ? "<span class=\"muted\">not run</span>" : c.skipped ? "<span class=\"warn\">skipped</span>"
                        : c.passed ? "<span class=\"ok\">passed</span>" : "<span class=\"bad\">failed</span>";
                b.append("<tr><td>").append(esc(c.type)).append("</td><td>").append(c.required ? "yes" : "no").append("</td><td>").append(outcome).append("</td><td>")
                        .append(c.millis == null ? "" : c.millis + " ms").append("</td><td>").append(esc(c.detail)).append("</td></tr>\n");
            }
            b.append("</table>\n");
        }
        if (v.screenshot != null) {
            b.append("<h3>Screenshot</h3>\n");
            Artefact s = v.screenshot;
            if (s.found && !s.purged) {
                b.append("<a href=\"").append(link(s.id)).append("\"><img class=\"shot\" alt=\"Screenshot of ").append(esc(v.name)).append("\" src=\"").append(link(s.id))
                        .append("\"></a><br>");
            } else {
                b.append("<div class=\"muted\">").append(s.purged ? "The image was removed at the end of its retention." : "The image is not available.").append("</div>");
            }
            b.append("<span class=\"mono\">").append(esc(s.key)).append(" sha256 ").append(esc(s.sha256)).append("</span>\n");
        }
        if (!v.proofs.isEmpty()) {
            b.append("<h3>File proofs</h3>\n<table><tr><th>File</th><th>Size</th><th>SHA-256</th><th>Method</th><th>Evidence</th></tr>\n");
            for (Artefact a : v.proofs) {
                String name = a.path != null ? a.path : a.name;
                b.append("<tr><td>").append(esc(name)).append("</td><td>").append(a.found ? esc(size(a.size)) : "").append("</td><td class=\"mono\">")
                        .append(esc(a.sha256)).append("</td><td>").append(esc(a.method == null ? "" : a.method)).append("</td><td>");
                if (a.found && !a.purged) {
                    b.append("<a href=\"").append(link(a.id)).append("\">").append(esc(a.key)).append("</a>");
                } else {
                    b.append("<span class=\"muted\">").append(a.purged ? "removed at end of retention" : "not available").append("</span>");
                }
                b.append("</td></tr>\n");
            }
            b.append("</table>\n");
        }
        b.append("</div>\n");
    }

    // ---------------------------------------------------------------- monthly report

    public static String monthly(Monthly m) {
        StringBuilder b = new StringBuilder(8192);
        head(b, PRODUCT + " monthly backup verification report " + m.period);
        b.append("<h1>Monthly backup verification report ").append(esc(m.period)).append("</h1>\n<div class=\"muted\">").append(PRODUCT).append(" Recovery Labs</div>\n");
        b.append("<table class=\"meta\">\n");
        row(b, "Customer", esc(m.customer));
        row(b, "Period", esc(time(m.periodStart)) + " to " + esc(time(m.periodEnd)));
        row(b, "Runs", String.valueOf(m.runs));
        row(b, "Verified", String.valueOf(m.verified));
        row(b, "Verified with warnings", String.valueOf(m.warnings));
        row(b, "Not verified", String.valueOf(m.notVerified));
        row(b, "Error", String.valueOf(m.errors));
        row(b, "Cancelled", String.valueOf(m.cancelled));
        Double rate = m.passRate();
        row(b, "Pass rate", rate == null ? "no run reached a verdict" : String.format("%.1f %%", rate));
        b.append("</table>\n");

        b.append("<h2>Latest verified restore point of each VM</h2>\n");
        if (m.latestVerified.isEmpty()) {
            b.append("<div class=\"bad\">No VM was verified this month.</div>\n");
        } else {
            b.append("<table><tr><th>Job</th><th>VM</th><th>Restore point</th><th>Age at the run</th><th>Verified</th><th>Run</th></tr>\n");
            for (VerifiedVm v : m.latestVerified) {
                b.append("<tr><td>").append(esc(v.job)).append("</td><td>").append(esc(v.vm)).append("</td><td>").append(esc(time(v.restorePointTime))).append("</td><td>")
                        .append(esc(age(v.rpoAgeSec))).append("</td><td>").append(esc(time(v.verified))).append("</td><td class=\"mono\">").append(esc(v.runUuid))
                        .append("</td></tr>\n");
            }
            b.append("</table>\n");
        }
        problems(b, "VMs never verified this month", m.neverVerified, "Every VM was verified at least once.");
        problems(b, "Stale backups", m.stale, "No restore point was too old.");

        b.append("<h2>Open failures</h2>\n");
        if (m.openFailures.isEmpty()) {
            b.append("<div class=\"ok\">No verification job is failing at the end of the report.</div>\n");
        } else {
            b.append("<table><tr><th>Job</th><th>Latest run</th><th>Result</th><th>When</th><th>Detail</th></tr>\n");
            for (OpenFailure f : m.openFailures) {
                b.append("<tr><td>").append(esc(f.job)).append("</td><td class=\"mono\">").append(esc(f.runUuid)).append("</td><td class=\"bad\">").append(esc(f.result))
                        .append("</td><td>").append(esc(time(f.when))).append("</td><td>").append(esc(f.message)).append("</td></tr>\n");
            }
            b.append("</table>\n");
        }
        b.append("<footer><div>Report generated ").append(esc(time(m.generated))).append(". Dry runs are not counted.</div></footer>\n</body></html>\n");
        return b.toString();
    }

    private static void problems(StringBuilder b, String title, List<NeverVerified> rows, String none) {
        b.append("<h2>").append(esc(title)).append("</h2>\n");
        if (rows.isEmpty()) {
            b.append("<div class=\"ok\">").append(esc(none)).append("</div>\n");
            return;
        }
        b.append("<table><tr><th>Job</th><th>VM</th><th>Reason</th></tr>\n");
        for (NeverVerified n : rows) {
            b.append("<tr><td>").append(esc(n.job)).append("</td><td>").append(esc(n.vm)).append("</td><td>").append(esc(n.reason)).append("</td></tr>\n");
        }
        b.append("</table>\n");
    }
}
