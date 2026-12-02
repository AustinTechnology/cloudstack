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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckResult;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckSpec;
import org.apache.commons.lang3.StringUtils;

/**
 * Turns a {@link CheckSpec} into the shell text the verifier runs and judges what came back (DESIGN 6.3). The verifier is driven through one QGA
 * {@code exec} of {@code /bin/sh} with the text on stdin, because the Proxmox exec call carries one {@code command} element through the shared client.
 * Every value that came from a job is single-quoted, so a hostile check parameter is data, never shell. Pure: no I/O, so each check type is tested
 * against recorded tool output.
 */
public final class CheckScripts {
    /** Output kept per check (DESIGN 6.2). */
    public static final int OUTPUT_CAP = 64 * 1024;
    /** A stored script and the text sent to the guest with its arguments. Proxmox caps {@code input-data} at 64 KiB. */
    public static final int SCRIPT_CAP = 64 * 1024;
    public static final int SCRIPT_TIMEOUT_MAX = 300;

    private static final Pattern HOST = Pattern.compile("^[A-Za-z0-9]([A-Za-z0-9._:-]{0,251}[A-Za-z0-9])?$");
    private static final Pattern URL = Pattern.compile("^https?://[^\\s'\"`\\\\]{1,1000}$");
    private static final Pattern WORD = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z_]+)\\s*}}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private CheckScripts() {
    }

    /** What an exec returned. */
    public static final class Outcome {
        public int exit;
        public String out = "";
        public String err = "";
        public boolean timedOut;

        public Outcome(int exit, String out, String err, boolean timedOut) {
            this.exit = exit;
            this.out = out == null ? "" : out;
            this.err = err == null ? "" : err;
            this.timedOut = timedOut;
        }
    }

    public interface Judge {
        CheckResult judge(Outcome o);
    }

    /** What to run and how to read the answer. */
    public static final class Plan {
        public final String interpreter;
        public final String stdin;
        public final int timeoutSec;
        public final Judge judge;

        Plan(String interpreter, String stdin, int timeoutSec, Judge judge) {
            this.interpreter = interpreter;
            this.stdin = stdin;
            this.timeoutSec = timeoutSec;
            this.judge = judge;
        }
    }

    // ---------------------------------------------------------------- quoting and parameters

    /** POSIX single-quote: safe for any value, including quotes and newlines. */
    public static String q(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    /** PowerShell single-quote: a quote is doubled. */
    public static String psq(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    /** The address part of {@code 10.1.2.15/24}. */
    public static String hostOf(String addressOrCidr) {
        String s = addressOrCidr == null ? "" : addressOrCidr.trim();
        int slash = s.indexOf('/');
        return slash < 0 ? s : s.substring(0, slash).trim();
    }

    private static String host(CheckSpec c, String param) {
        String h = c.params.get(param);
        if (StringUtils.isBlank(h)) {
            h = hostOf(c.testIp);
        }
        if (StringUtils.isBlank(h)) {
            throw new IllegalArgumentException("The check has no target: the job VM has no test IP and the check gives no " + param);
        }
        h = h.trim();
        if (!HOST.matcher(h).matches()) {
            throw new IllegalArgumentException("'" + h + "' is not a host name or address");
        }
        return h;
    }

    private static int intParam(CheckSpec c, String name, int dflt, int min, int max) {
        String v = c.params.get(name);
        if (StringUtils.isBlank(v)) {
            return dflt;
        }
        try {
            int n = Integer.parseInt(v.trim());
            if (n < min || n > max) {
                throw new IllegalArgumentException(name + " must be " + min + " to " + max);
            }
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " is not a number: " + v);
        }
    }

    private static int timeout(CheckSpec c) {
        return Math.max(10, Math.min(c.timeoutSec, SCRIPT_TIMEOUT_MAX));
    }

    private static String word(CheckSpec c, String name, String dflt) {
        String v = c.params.get(name);
        if (StringUtils.isBlank(v)) {
            return dflt;
        }
        if (!WORD.matcher(v.trim()).matches()) {
            throw new IllegalArgumentException(name + " has characters that are not allowed: " + v);
        }
        return v.trim();
    }

    private static boolean timedOut(Outcome o) {
        return o.timedOut || o.exit == 124 || o.exit == 137;
    }

    private static String firstLine(String s) {
        for (String line : s.split("\\R")) {
            if (!line.trim().isEmpty()) {
                return StringUtils.abbreviate(line.trim(), 200);
            }
        }
        return "";
    }

    private static CheckResult result(boolean passed, String detail, Outcome o) {
        CheckResult r = passed ? CheckResult.pass(detail) : CheckResult.fail(detail);
        r.output = o.out + (o.err.isEmpty() ? "" : (o.out.isEmpty() ? "" : "\n") + "[stderr]\n" + o.err);
        return r;
    }

    // ---------------------------------------------------------------- the check types

    /** The plan of ping, tcp, http, dns or ldap. Throws {@link IllegalArgumentException} for a check the job got wrong. */
    public static Plan plan(CheckSpec c) {
        String type = c.type == null ? "" : c.type.toLowerCase(Locale.ROOT);
        switch (type) {
            case "ping":
                return ping(c);
            case "tcp":
                return tcp(c);
            case "http":
                return http(c);
            case "dns":
                return dns(c);
            case "ldap":
                return ldap(c);
            default:
                throw new IllegalArgumentException("The verifier does not run a '" + c.type + "' check");
        }
    }

    private static Plan ping(CheckSpec c) {
        String h = host(c, "host");
        int count = intParam(c, "count", 5, 1, 10);
        int t = timeout(c);
        String stdin = "H=" + q(h) + "\nexec timeout -k 2 " + t + " ping -c " + count + " -W 2 \"$H\"\n";
        Pattern received = Pattern.compile("(\\d+) (?:packets )?received");
        return new Plan("/bin/sh", stdin, t, o -> {
            if (timedOut(o)) {
                return result(false, "ping timed out after " + t + " s", o);
            }
            Matcher m = received.matcher(o.out);
            int got = m.find() ? Integer.parseInt(m.group(1)) : (o.exit == 0 ? 1 : 0);
            if (o.exit == 0 && got >= 1) {
                return result(true, got + " of " + count + " replies from " + h, o);
            }
            return result(false, "no reply from " + h + (o.err.isEmpty() ? "" : ": " + firstLine(o.err)), o);
        });
    }

    private static Plan tcp(CheckSpec c) {
        String h = host(c, "host");
        int port = intParam(c, "port", -1, 1, 65535);
        if (port < 0) {
            throw new IllegalArgumentException("A tcp check needs params.port");
        }
        int t = timeout(c);
        String stdin = "H=" + q(h) + "\nexec timeout -k 2 " + t + " nc -z -w 5 \"$H\" " + port + "\n";
        return new Plan("/bin/sh", stdin, t, o -> {
            if (timedOut(o)) {
                return result(false, "tcp connect to " + h + ":" + port + " timed out", o);
            }
            if (o.exit == 0) {
                return result(true, "connected to " + h + ":" + port, o);
            }
            return result(false, "cannot connect to " + h + ":" + port + (o.err.isEmpty() ? "" : ": " + firstLine(o.err)), o);
        });
    }

    /** True when {@code code} is in a list such as {@code 200,301-302}. */
    public static boolean statusAccepted(String spec, int code) {
        for (String part : spec.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) {
                continue;
            }
            int dash = p.indexOf('-');
            try {
                if (dash < 0) {
                    if (Integer.parseInt(p) == code) {
                        return true;
                    }
                } else if (code >= Integer.parseInt(p.substring(0, dash).trim()) && code <= Integer.parseInt(p.substring(dash + 1).trim())) {
                    return true;
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("status is a list such as 200,301-302: " + spec);
            }
        }
        return false;
    }

    private static Plan http(CheckSpec c) {
        String url = c.params.get("url");
        if (StringUtils.isBlank(url)) {
            String scheme = word(c, "scheme", "http").toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                throw new IllegalArgumentException("scheme is http or https");
            }
            String h = host(c, "host");
            int port = intParam(c, "port", scheme.equals("https") ? 443 : 80, 1, 65535);
            String path = StringUtils.defaultIfBlank(c.params.get("path"), "/");
            url = scheme + "://" + (h.contains(":") ? "[" + h + "]" : h) + ":" + port + (path.startsWith("/") ? path : "/" + path);
        }
        url = url.trim();
        if (!URL.matcher(url).matches()) {
            throw new IllegalArgumentException("The url is not an http or https address without spaces or quotes");
        }
        String method = word(c, "method", "GET").toUpperCase(Locale.ROOT);
        if (!method.equals("GET") && !method.equals("HEAD")) {
            throw new IllegalArgumentException("method is GET or HEAD");
        }
        String expect = StringUtils.defaultIfBlank(c.params.get("status"), "200");
        statusAccepted(expect, 0);
        String regex = c.params.get("regex");
        Pattern body = null;
        if (StringUtils.isNotBlank(regex)) {
            try {
                body = Pattern.compile(regex, Pattern.DOTALL);
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("regex is not valid: " + e.getDescription());
            }
        }
        boolean verify = Boolean.parseBoolean(StringUtils.defaultIfBlank(c.params.get("verify_tls"), "false"));
        int t = timeout(c);
        String stdin = "U=" + q(url) + "\nB=$(mktemp)\n"
                + "C=$(timeout -k 2 " + t + " curl -sS" + (verify ? "" : " -k") + " -X " + method + " --max-time " + Math.max(5, t - 3) + " -o \"$B\" -w '%{http_code}' \"$U\")\n"
                + "R=$?\necho \"RL_HTTP_CODE=$C\"\necho \"RL_RC=$R\"\necho RL_BODY_BEGIN\nhead -c " + OUTPUT_CAP + " \"$B\"\nrm -f \"$B\"\nexit 0\n";
        final String shown = url;
        final Pattern bodyRegex = body;
        return new Plan("/bin/sh", stdin, t, o -> {
            Matcher code = Pattern.compile("(?m)^RL_HTTP_CODE=(\\d+)").matcher(o.out);
            Matcher rc = Pattern.compile("(?m)^RL_RC=(\\d+)").matcher(o.out);
            int status = code.find() ? Integer.parseInt(code.group(1)) : 0;
            int curl = rc.find() ? Integer.parseInt(rc.group(1)) : -1;
            int at = o.out.indexOf("RL_BODY_BEGIN\n");
            String content = at < 0 ? "" : o.out.substring(at + "RL_BODY_BEGIN\n".length());
            if (timedOut(o) || curl == 124) {
                return result(false, "http request to " + shown + " timed out", o);
            }
            if (curl != 0) {
                return result(false, "http request to " + shown + " failed (curl exit " + curl + ")" + (o.err.isEmpty() ? "" : ": " + firstLine(o.err)), o);
            }
            if (!statusAccepted(expect, status)) {
                return result(false, "http " + status + " from " + shown + ", expected " + expect, o);
            }
            if (bodyRegex != null && !bodyRegex.matcher(content).find()) {
                return result(false, "http " + status + " from " + shown + " but the body does not match " + bodyRegex.pattern(), o);
            }
            return result(true, "http " + status + " from " + shown, o);
        });
    }

    private static Plan dns(CheckSpec c) {
        String server = host(c, "server");
        String name = c.params.get("name");
        if (StringUtils.isBlank(name) || !HOST.matcher(name.trim()).matches()) {
            throw new IllegalArgumentException("A dns check needs params.name, the name to look up");
        }
        name = name.trim();
        String type = word(c, "type", "A").toUpperCase(Locale.ROOT);
        int port = intParam(c, "port", 53, 1, 65535);
        boolean needAnswer = !"false".equalsIgnoreCase(c.params.get("answer"));
        int t = timeout(c);
        String stdin = "S=" + q(server) + "\nN=" + q(name) + "\nexec timeout -k 2 " + t + " dig +time=3 +tries=1 -p " + port + " @\"$S\" \"$N\" " + type + "\n";
        final String asked = name + " " + type + " @" + server;
        return new Plan("/bin/sh", stdin, t, o -> {
            if (timedOut(o)) {
                return result(false, "dns query " + asked + " timed out", o);
            }
            Matcher status = Pattern.compile("status: ([A-Z]+)").matcher(o.out);
            Matcher answers = Pattern.compile("ANSWER: (\\d+)").matcher(o.out);
            String st = status.find() ? status.group(1) : "";
            int n = answers.find() ? Integer.parseInt(answers.group(1)) : 0;
            if (o.exit != 0 || st.isEmpty()) {
                return result(false, "no dns answer for " + asked + (o.exit == 0 ? "" : " (dig exit " + o.exit + ")"), o);
            }
            if (!"NOERROR".equals(st)) {
                return result(false, "dns " + st + " for " + asked, o);
            }
            if (needAnswer && n < 1) {
                return result(false, "dns answered NOERROR with no records for " + asked, o);
            }
            return result(true, "dns " + st + ", " + n + " record(s) for " + asked, o);
        });
    }

    private static Plan ldap(CheckSpec c) {
        String h = host(c, "host");
        String scheme = word(c, "scheme", "ldap").toLowerCase(Locale.ROOT);
        if (!scheme.equals("ldap") && !scheme.equals("ldaps")) {
            throw new IllegalArgumentException("scheme is ldap or ldaps");
        }
        int port = intParam(c, "port", scheme.equals("ldaps") ? 636 : 389, 1, 65535);
        String base = StringUtils.defaultString(c.params.get("base"));
        if (base.length() > 512) {
            throw new IllegalArgumentException("base is too long");
        }
        int t = timeout(c);
        String uri = scheme + "://" + (h.contains(":") ? "[" + h + "]" : h) + ":" + port;
        String stdin = "U=" + q(uri) + "\nBASE=" + q(base) + "\nexec timeout -k 2 " + t + (scheme.equals("ldaps") ? " env LDAPTLS_REQCERT=never" : "")
                + " ldapsearch -x -H \"$U\" -b \"$BASE\" -s base -l 5 -o nettimeout=5\n";
        return new Plan("/bin/sh", stdin, t, o -> {
            if (timedOut(o)) {
                return result(false, "ldap search of " + uri + " timed out", o);
            }
            if (o.exit == 0) {
                return result(true, "ldap answered at " + uri, o);
            }
            return result(false, "ldap search of " + uri + " failed (exit " + o.exit + ")" + (o.err.isEmpty() ? "" : ": " + firstLine(o.err)), o);
        });
    }

    // ---------------------------------------------------------------- stored scripts

    /** Replaces {@code {{ip}}} and {@code {{vm}}} in a script argument string. */
    static String template(String args, CheckSpec c) {
        Matcher m = PLACEHOLDER.matcher(args);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String key = m.group(1).toLowerCase(Locale.ROOT);
            String value;
            if (key.equals("ip")) {
                value = hostOf(c.testIp);
            } else if (key.equals("vm")) {
                value = StringUtils.defaultString(c.vmName);
            } else {
                throw new IllegalArgumentException("Unknown placeholder {{" + m.group(1) + "}} in the script arguments (use {{ip}} or {{vm}})");
            }
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        return out.toString();
    }

    /**
     * The plan of a stored script. {@code guest=false} runs it on the verifier (sh, under {@code timeout}); {@code guest=true} runs it in the restored VM
     * (sh or PowerShell), where the poll deadline is the only limit because Proxmox has no kill call.
     */
    public static Plan scriptPlan(CheckSpec c, String name, int version, String body, String interpreter, int scriptTimeout, boolean guest) {
        if (body.getBytes(StandardCharsets.UTF_8).length > SCRIPT_CAP) {
            throw new IllegalArgumentException("Script " + name + " is larger than 64 KiB");
        }
        int t = Math.max(1, Math.min(scriptTimeout, SCRIPT_TIMEOUT_MAX));
        String ip = hostOf(c.testIp);
        String vm = StringUtils.defaultString(c.vmName);
        List<String> args = new ArrayList<>();
        String raw = c.params.get("args");
        if (StringUtils.isNotBlank(raw)) {
            for (String a : template(raw, c).trim().split("\\s+")) {
                if (!a.isEmpty()) {
                    args.add(a);
                }
            }
        }
        StringBuilder text = new StringBuilder();
        String cmd;
        boolean powershell = "powershell".equals(interpreter);
        if (powershell) {
            if (!guest) {
                throw new IllegalArgumentException("Script " + name + " is a PowerShell script: it runs in a Windows guest (where=guest), not on the verifier");
            }
            text.append("$env:RL_IP=").append(psq(ip)).append("\n$env:RL_VM=").append(psq(vm)).append("\n");
            text.append("$global:RlArgs=@(");
            for (int i = 0; i < args.size(); i++) {
                text.append(i == 0 ? "" : ",").append(psq(args.get(i)));
            }
            text.append(")\n").append(body.replace("\r\n", "\n")).append("\n");
            cmd = "powershell.exe";
        } else {
            String cleaned = body.replace("\r\n", "\n");
            String delimiter;
            do {
                delimiter = "RL_EOF_" + Long.toHexString(RANDOM.nextLong() & Long.MAX_VALUE);
            } while (cleaned.contains(delimiter));
            text.append("RL_IP=").append(q(ip)).append("\nRL_VM=").append(q(vm)).append("\nexport RL_IP RL_VM\nset --");
            for (String a : args) {
                text.append(' ').append(q(a));
            }
            text.append("\nF=$(mktemp)\ncat > \"$F\" <<'").append(delimiter).append("'\n").append(cleaned);
            if (!cleaned.endsWith("\n")) {
                text.append('\n');
            }
            text.append(delimiter).append('\n');
            text.append("timeout -k 5 ").append(t).append(" /bin/sh \"$F\" \"$@\" </dev/null\nR=$?\nrm -f \"$F\"\nexit $R\n");
            cmd = "/bin/sh";
        }
        String stdin = text.toString();
        if (stdin.getBytes(StandardCharsets.UTF_8).length > SCRIPT_CAP) {
            throw new IllegalArgumentException("Script " + name + " v" + version + " with its arguments is larger than the 64 KiB Proxmox accepts: shorten it");
        }
        final String label = "script " + name + " v" + version;
        return new Plan(cmd, stdin, t, o -> {
            if (timedOut(o)) {
                return result(false, label + " timed out after " + t + " s", o);
            }
            if (o.exit == 0) {
                return result(true, label + " exited 0", o);
            }
            return result(false, label + " exited " + o.exit + (o.err.isEmpty() ? "" : ": " + firstLine(o.err)), o);
        });
    }

    /** Caps text at the output limit, on a character boundary, and says so. */
    public static String cap(String s) {
        if (s == null) {
            return "";
        }
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        if (b.length <= OUTPUT_CAP) {
            return s;
        }
        String cut = new String(b, 0, OUTPUT_CAP, StandardCharsets.UTF_8);
        return cut + "\n[output truncated at 64 KiB]";
    }

    static long ipv4(String s) {
        String[] p = s.trim().split("\\.");
        if (p.length != 4) {
            return -1;
        }
        long v = 0;
        for (String x : p) {
            try {
                int n = Integer.parseInt(x);
                if (n < 0 || n > 255) {
                    return -1;
                }
                v = (v << 8) | n;
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return v;
    }

    static String toDotted(long v) {
        return ((v >> 24) & 255) + "." + ((v >> 16) & 255) + "." + ((v >> 8) & 255) + "." + (v & 255);
    }

    /**
     * The verifier address for the subnet of a job VM's test IP ({@code 10.1.2.15} or {@code 10.1.2.15/24}; no prefix means /24): the last usable
     * host, or the one before when that is the VM itself. Null when the test IP is not IPv4 or the subnet is too small to share.
     */
    public static String verifierAddress(String testIp, String pinnedCidr) {
        if (StringUtils.isNotBlank(pinnedCidr)) {
            return pinnedCidr.trim();
        }
        if (StringUtils.isBlank(testIp)) {
            return null;
        }
        String s = testIp.trim();
        int slash = s.indexOf('/');
        long vm = ipv4(slash < 0 ? s : s.substring(0, slash));
        if (vm < 0) {
            return null;
        }
        int prefix = 24;
        if (slash >= 0) {
            try {
                prefix = Integer.parseInt(s.substring(slash + 1).trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (prefix < 8 || prefix > 30) {
            return null;
        }
        long mask = (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        long network = vm & mask;
        long broadcast = network | (~mask & 0xFFFFFFFFL);
        long pick = broadcast - 1;
        if (pick == vm) {
            pick = broadcast - 2;
        }
        return toDotted(pick) + "/" + prefix;
    }

    /** The network part of a CIDR, to tell whether the verifier already has an address on a subnet. */
    public static String networkOf(String cidr) {
        int slash = cidr.indexOf('/');
        if (slash < 0) {
            return cidr;
        }
        long a = ipv4(cidr.substring(0, slash));
        int prefix;
        try {
            prefix = Integer.parseInt(cidr.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return cidr;
        }
        if (a < 0 || prefix < 0 || prefix > 32) {
            return cidr;
        }
        long mask = prefix == 0 ? 0 : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        return toDotted(a & mask) + "/" + prefix;
    }
}
