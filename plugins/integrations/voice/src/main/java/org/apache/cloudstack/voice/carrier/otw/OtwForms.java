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
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringEscapeUtils;

/**
 * Port of the Python client's {@code _FormParser}, {@code _find_form}, {@code _pairs}, {@code _flash} and CSRF regexes (DESIGN 2.2).
 * jsoup is not on the fork's classpath, so this is a small hand-written scanner that collects each form's successful controls the way a
 * browser would. It is deliberately forgiving: the portal's pages are generated Metronic templates.
 */
public final class OtwForms {
    private static final Pattern CSRF_INPUT = Pattern.compile("name=\"csrf_token\"\\s+value=\"([0-9a-fA-F]+)\"");
    private static final Pattern CSRF_INPUT_REVERSED = Pattern.compile("value=\"([0-9a-fA-F]+)\"\\s+name=\"csrf_token\"");
    private static final Pattern CSRF_JS = Pattern.compile("csrf_token:\\s*'([0-9a-fA-F]+)'");
    private static final Pattern ALERT = Pattern.compile("<div[^>]*class=\"[^\"]*\\balert-(success|danger|warning|info)\\b[^\"]*\"[^>]*>(.*?)</div>", Pattern.DOTALL);
    private static final Pattern FORM_ERROR = Pattern.compile("<span[^>]*class=\"help-block[^\"]*form-error[^\"]*\"[^>]*>(.*?)</span>", Pattern.DOTALL);
    private static final Pattern H1 = Pattern.compile("<h1[^>]*>(.*?)</h1>", Pattern.DOTALL);

    private OtwForms() {
    }

    /** One form control. {@code value} is null for an unchecked checkbox or radio (not a successful control). */
    public static final class Field {
        public final String name;
        public final String value;
        public final String type;
        /** The control's own value attribute: for a radio the option it offers, even when unchecked. */
        public final String option;

        Field(String name, String value, String type, String option) {
            this.name = name;
            this.value = value;
            this.type = type;
            this.option = option;
        }
    }

    public static final class Form {
        public final String action;
        public final String method;
        public final String id;
        public final List<Field> fields = new ArrayList<>();

        Form(String action, String method, String id) {
            this.action = action;
            this.method = method;
            this.id = id;
        }

        /** Successful controls as (name, value) pairs in document order. */
        public List<String[]> pairs() {
            List<String[]> out = new ArrayList<>();
            for (Field f : fields) {
                if (f.value != null) {
                    out.add(new String[] {f.name, f.value});
                }
            }
            return out;
        }

        /** The option values of a radio group, checked or not, in page order. */
        public List<String> radioOptions(String name) {
            List<String> out = new ArrayList<>();
            for (Field f : fields) {
                if (f.name.equals(name) && "radio".equals(f.type)) {
                    out.add(f.option);
                }
            }
            return out;
        }

        public String first(String name) {
            for (Field f : fields) {
                if (f.name.equals(name) && f.value != null) {
                    return f.value;
                }
            }
            return null;
        }
    }

    /** Alert boxes of a response page. Only {@code error} means failure; {@code warning} includes static banners. */
    public static final class Flash {
        public final List<String> success = new ArrayList<>();
        public final List<String> error = new ArrayList<>();
        public final List<String> warning = new ArrayList<>();
    }

    // ---------------------------------------------------------------- parsing

    private static final class Tag {
        String name;
        boolean closing;
        final Map<String, String> attrs = new LinkedHashMap<>();
        int end;
    }

    private static Tag readTag(String s, int lt) {
        int n = s.length();
        int i = lt + 1;
        Tag t = new Tag();
        if (i < n && s.charAt(i) == '/') {
            t.closing = true;
            i++;
        }
        int ns = i;
        while (i < n && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '-')) {
            i++;
        }
        t.name = s.substring(ns, i).toLowerCase(Locale.ROOT);
        while (i < n) {
            char c = s.charAt(i);
            if (c == '>') {
                i++;
                break;
            }
            if (Character.isWhitespace(c) || c == '/') {
                i++;
                continue;
            }
            int as = i;
            while (i < n && !Character.isWhitespace(s.charAt(i)) && s.charAt(i) != '=' && s.charAt(i) != '>' && s.charAt(i) != '/') {
                i++;
            }
            String an = s.substring(as, i).toLowerCase(Locale.ROOT);
            while (i < n && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
            String av = "";
            if (i < n && s.charAt(i) == '=') {
                i++;
                while (i < n && Character.isWhitespace(s.charAt(i))) {
                    i++;
                }
                if (i < n && (s.charAt(i) == '"' || s.charAt(i) == '\'')) {
                    char q = s.charAt(i++);
                    int vs = i;
                    while (i < n && s.charAt(i) != q) {
                        i++;
                    }
                    av = s.substring(vs, Math.min(i, n));
                    i++;
                } else {
                    int vs = i;
                    while (i < n && !Character.isWhitespace(s.charAt(i)) && s.charAt(i) != '>') {
                        i++;
                    }
                    av = s.substring(vs, i);
                }
            }
            if (!an.isEmpty()) {
                t.attrs.put(an, unescape(av));
            }
        }
        t.end = i;
        return t;
    }

    /** ASCII-only lower-casing keeps the length, so indexes into the lower-cased copy are valid in the page. */
    private static String asciiLower(String s) {
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] >= 'A' && c[i] <= 'Z') {
                c[i] = (char) (c[i] + 32);
            }
        }
        return new String(c);
    }

    public static List<Form> parse(String page) {
        List<Form> forms = new ArrayList<>();
        String lower = asciiLower(page);
        Form cur = null;
        String selName = null;
        boolean selMulti = false;
        List<String> selChosen = new ArrayList<>();
        String selFirst = null;
        int i = 0;
        int n = page.length();
        while (i < n) {
            int lt = page.indexOf('<', i);
            if (lt < 0) {
                break;
            }
            if (page.startsWith("<!--", lt)) {
                int e = page.indexOf("-->", lt + 4);
                i = e < 0 ? n : e + 3;
                continue;
            }
            if (lt + 1 >= n || page.charAt(lt + 1) == '!' || page.charAt(lt + 1) == '?') {
                int e = page.indexOf('>', lt);
                i = e < 0 ? n : e + 1;
                continue;
            }
            Tag t = readTag(page, lt);
            i = t.end;
            if (t.name.isEmpty()) {
                continue;
            }
            if (!t.closing && ("script".equals(t.name) || "style".equals(t.name))) {
                int e = lower.indexOf("</" + t.name, i);
                i = e < 0 ? n : e;
                continue;
            }
            if (t.closing) {
                if ("select".equals(t.name) && selName != null && cur != null) {
                    List<String> vals = new ArrayList<>(selChosen);
                    if (vals.isEmpty() && !selMulti && selFirst != null) {
                        vals.add(selFirst);
                    }
                    for (String v : vals) {
                        cur.fields.add(new Field(selName, v, "select", null));
                    }
                    selName = null;
                } else if ("form".equals(t.name)) {
                    cur = null;
                }
                continue;
            }
            if ("form".equals(t.name)) {
                String method = t.attrs.containsKey("method") ? t.attrs.get("method").toLowerCase(Locale.ROOT) : "get";
                cur = new Form(t.attrs.get("action"), method, t.attrs.get("id"));
                forms.add(cur);
                continue;
            }
            if (cur == null) {
                continue;
            }
            String name = t.attrs.get("name");
            boolean named = name != null && !name.isEmpty();
            if ("input".equals(t.name) && named) {
                String type = t.attrs.containsKey("type") ? t.attrs.get("type").toLowerCase(Locale.ROOT) : "text";
                boolean cbOrRadio = "checkbox".equals(type) || "radio".equals(type);
                if (cbOrRadio && !t.attrs.containsKey("checked")) {
                    cur.fields.add(new Field(name, null, type, t.attrs.getOrDefault("value", "on")));
                    continue;
                }
                if ("submit".equals(type) || "button".equals(type) || "image".equals(type) || "file".equals(type)) {
                    continue;
                }
                cur.fields.add(new Field(name, t.attrs.getOrDefault("value", cbOrRadio ? "on" : ""), type, t.attrs.get("value")));
            } else if ("select".equals(t.name) && named) {
                selName = name;
                selMulti = t.attrs.containsKey("multiple");
                selChosen = new ArrayList<>();
                selFirst = null;
            } else if ("option".equals(t.name) && selName != null) {
                String v = t.attrs.getOrDefault("value", "");
                if (selFirst == null) {
                    selFirst = v;
                }
                if (t.attrs.containsKey("selected")) {
                    selChosen.add(v);
                }
            } else if ("textarea".equals(t.name) && named) {
                int e = lower.indexOf("</textarea", i);
                String body = page.substring(i, e < 0 ? n : e);
                cur.fields.add(new Field(name, unescape(body), "textarea", null));
                i = e < 0 ? n : e;
            }
        }
        return forms;
    }

    /** The first form whose action matches the regex; fails like the Python client when the session expired or the page changed. */
    public static Form find(String page, String actionRegex) {
        Pattern p = Pattern.compile(actionRegex);
        for (Form f : parse(page)) {
            if (f.action != null && p.matcher(f.action).find()) {
                return f;
            }
        }
        throw new OtwException("form matching '" + actionRegex + "' not found (session expired or page changed?)");
    }

    /**
     * The visible text after each radio input of the group {@code name}, keyed by the option value, in page order: the label a person reads
     * ({@code <label><input type="radio" name="address" value="GAWA_1"/>LEVEL 2, 541 HAY ST ...</label>}).
     */
    public static Map<String, String> radioLabels(String html, String name) {
        Map<String, String> out = new LinkedHashMap<>();
        String page = html.replaceAll("(?is)<script\\b.*?</script>", "");
        String lower = asciiLower(page);
        int i = 0;
        while ((i = lower.indexOf("<input", i)) >= 0) {
            Tag t = readTag(page, i);
            i = Math.max(t.end, i + 6);
            String type = t.attrs.getOrDefault("type", "");
            if (!"radio".equalsIgnoreCase(type) || !name.equals(t.attrs.get("name"))) {
                continue;
            }
            int stop = lower.indexOf("</label", t.end);
            int next = lower.indexOf("<input", t.end);
            if (stop < 0 || (next >= 0 && next < stop)) {
                stop = next < 0 ? Math.min(page.length(), t.end + 300) : next;
            }
            out.put(t.attrs.getOrDefault("value", "on"), text(page.substring(t.end, stop)));
        }
        return out;
    }

    // ---------------------------------------------------------------- page helpers

    /** The per-session CSRF value, from a hidden input or from the page's DataTables script; null when the page has none. */
    public static String csrf(String page) {
        for (Pattern p : new Pattern[] {CSRF_INPUT, CSRF_INPUT_REVERSED, CSRF_JS}) {
            Matcher m = p.matcher(page);
            if (m.find()) {
                return m.group(1);
            }
        }
        return null;
    }

    public static Flash flash(String page) {
        Flash out = new Flash();
        Matcher m = ALERT.matcher(page);
        while (m.find()) {
            String txt = text(m.group(2));
            if (txt.isEmpty() || txt.startsWith("Currently viewing") || txt.contains("will not be saved until")) {
                continue;
            }
            switch (m.group(1)) {
                case "success":
                    out.success.add(txt);
                    break;
                case "danger":
                    out.error.add(txt);
                    break;
                default:
                    out.warning.add(txt);
                    break;
            }
        }
        Matcher fe = FORM_ERROR.matcher(page);
        while (fe.find()) {
            out.error.add(fe.group(1).replaceAll("<[^>]+>", "").trim());
        }
        return out;
    }

    /** The first {@code alert-danger} text, else the page's {@code <h1>}, else null. Used when HTML arrives where JSON or CSV was expected. */
    public static String pageError(String page) {
        Flash f = flash(page);
        if (!f.error.isEmpty()) {
            return f.error.get(0);
        }
        Matcher h = H1.matcher(page);
        if (h.find()) {
            String t = text(h.group(1));
            return t.isEmpty() ? null : t;
        }
        return null;
    }

    /** Tags stripped, entities decoded, whitespace collapsed. */
    public static String text(String html) {
        return unescape(html.replaceAll("<[^>]+>", " ")).replaceAll("\\s+", " ").trim();
    }

    public static String unescape(String s) {
        return s == null || s.indexOf('&') < 0 ? s : StringEscapeUtils.unescapeHtml4(s);
    }

    /** Pairs for a request log line: every field whose name contains {@code password} is masked. */
    public static String mask(List<String[]> pairs) {
        StringBuilder sb = new StringBuilder();
        for (String[] p : pairs) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            String v = p[0].toLowerCase(Locale.ROOT).contains("password") ? "***" : (p[1] == null ? "" : p[1]);
            sb.append(p[0]).append('=').append(v.length() > 40 ? v.substring(0, 40) + "..." : v);
        }
        return sb.toString();
    }
}
