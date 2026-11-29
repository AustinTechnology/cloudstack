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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The Java port of {@code otw_voice.py}'s session handling (DESIGN 2.2). One session per provider: one cookie store, one CSRF value, one
 * fair lock, so requests to the portal are strictly serial.
 *
 * <ul>
 * <li>Login is {@code GET /login} for the CSRF value, {@code POST /login}, an optional {@code /change_company} choice, then a whoami check that
 * the session is on the provider's account.</li>
 * <li>Every response is checked for a redirect to {@code /login} or {@code /}. A read is retried once after re-login; a write is not: the
 * session is re-established and {@link OtwException.SessionExpired} tells the caller to re-read the object. A billable confirm is never retried.</li>
 * <li>JSON and CSV calls refuse an HTML page and report its {@code alert-danger} or {@code <h1>} text. gzip bodies without a
 * {@code Content-Encoding} header are inflated by their magic bytes.</li>
 * <li>Request logs mask every field whose name contains {@code password}. Response bodies are never logged.</li>
 * </ul>
 */
public class OtwSession {
    private static final Logger LOG = LogManager.getLogger(OtwSession.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern VIEWING = Pattern.compile("Currently viewing:\\s*(?:<[^>]+>\\s*)*([^<]+)");
    private static final Pattern NETSIP = Pattern.compile("netsip_account['\"]?\\s*[:=]\\s*['\"]?(\\d+)");
    static final int MAX_CONSECUTIVE_LOGIN_FAILURES = 3;

    /** The shared request budget of a provider (DESIGN 3.3). Throws {@code VoiceBudgetException} when no slot frees in time. */
    public interface Budget {
        void acquire(CallPriority priority);
    }

    /** Tells the owner about conditions that deserve an alert (alert type 122). */
    public interface Listener {
        void loginLocked(String reason);

        void loginOk();
    }

    /** What a session needs to know about the account it serves. */
    public static class Config {
        public String username;
        public String password;
        public String accountRef;
        /** The NetSIP account the session must show, or null to accept whatever the portal reports. */
        public String netsipAccount;
        public IntSupplier maxLoginsPerHour = () -> 4;
    }

    public static final class Whoami {
        public final String viewing;
        public final String netsipAccount;

        Whoami(String viewing, String netsipAccount) {
            this.viewing = viewing;
            this.netsipAccount = netsipAccount;
        }
    }

    /** The outcome of a form post. */
    public static final class Submitted {
        public final String finalPath;
        public final OtwForms.Flash flash;
        public final String page;

        Submitted(String finalPath, OtwForms.Flash flash, String page) {
            this.finalPath = finalPath;
            this.flash = flash;
            this.page = page;
        }
    }

    private final Config cfg;
    private final OtwTransport transport;
    private final Budget budget;
    private final Listener listener;
    private final LongSupplier clock;
    private final ReentrantLock lock = new ReentrantLock(true);
    private final Deque<Long> logins = new ArrayDeque<>();
    private volatile boolean loggedIn;
    private volatile String csrf;
    private Whoami who;
    private int loginFailures;

    public OtwSession(Config cfg, OtwTransport transport, Budget budget, Listener listener, LongSupplier clock) {
        this.cfg = cfg;
        this.transport = transport;
        this.budget = budget;
        this.listener = listener;
        this.clock = clock;
    }

    public OtwSession(Config cfg, OtwTransport transport, Budget budget) {
        this(cfg, transport, budget, null, System::currentTimeMillis);
    }

    // ---------------------------------------------------------------- transport

    private OtwTransport.Response once(String method, String path, List<String[]> query, List<String[]> form, boolean xhr, String accept,
            CallPriority prio) {
        budget.acquire(prio);
        OtwTransport.Request r = new OtwTransport.Request(method, path);
        if (query != null) {
            r.query.addAll(query);
        }
        r.form = form;
        // /voice/routing/* answers HTTP 500 to X-Requested-With: it wants Accept: application/json and no XHR header
        if (path.startsWith("/voice/routing/")) {
            r.headers.put("Accept", accept == null ? "application/json" : accept);
        } else {
            if (xhr) {
                r.headers.put("X-Requested-With", "XMLHttpRequest");
            }
            if (accept != null) {
                r.headers.put("Accept", accept);
                r.headers.put("Content-Type", accept);
            }
        }
        if (LOG.isDebugEnabled()) {
            LOG.debug("OTW {} {}{}", method, path, form == null ? "" : " [" + OtwForms.mask(form) + "]");
        }
        try {
            return transport.execute(r);
        } catch (IOException e) {
            throw new OtwException(method + " " + path + " failed: " + e.getMessage(), e);
        }
    }

    private static boolean isLoginRedirect(OtwTransport.Response r, String requested) {
        String p = r.finalPath == null ? "" : r.finalPath;
        boolean landedOnLogin = "/login".equals(p) || "/".equals(p);
        boolean askedForLogin = "/login".equals(requested) || "/".equals(requested);
        return landedOnLogin && !askedForLogin;
    }

    private OtwTransport.Response exchange(String method, String path, List<String[]> query, List<String[]> form, boolean xhr, String accept,
            CallPriority prio, boolean retryable) {
        lock.lock();
        try {
            ensureLoggedIn(prio);
            OtwTransport.Response r = once(method, path, query, form, xhr, accept, prio);
            if (isLoginRedirect(r, path)) {
                expire();
                login(prio);
                if (!retryable) {
                    throw new OtwException.SessionExpired("session expired before submit; nothing sent");
                }
                r = once(method, path, query, form, xhr, accept, prio);
                if (isLoginRedirect(r, path)) {
                    throw new OtwException("not logged in (session expired) for " + path);
                }
            }
            if (r.status < 200 || r.status >= 300) {
                throw new OtwException(method + " " + path + " -> HTTP " + r.status);
            }
            return r;
        } finally {
            lock.unlock();
        }
    }

    private void expire() {
        loggedIn = false;
        csrf = null;
        who = null;
    }

    // ---------------------------------------------------------------- reads

    public String page(String path, CallPriority prio) {
        return exchange("GET", path, null, null, false, null, prio, true).text();
    }

    public JsonNode getJson(String path, List<String[]> query, CallPriority prio) {
        return json(path, exchange("GET", path, query, null, true, null, prio, true));
    }

    /** A DataTables-style POST with the page's CSRF token; read only. */
    public JsonNode postJson(String path, List<String[]> form, CallPriority prio) {
        return json(path, exchange("POST", path, null, form, true, null, prio, true));
    }

    private static JsonNode json(String path, OtwTransport.Response r) {
        String t = r.text();
        String trimmed = t.stripLeading();
        if (trimmed.startsWith("<") || r.contentType.toLowerCase().contains("text/html")) {
            String why = OtwForms.pageError(t);
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
                throw new OtwException(path + " returned HTML, not JSON" + (why == null ? "" : ": " + why));
            }
        }
        try {
            return MAPPER.readTree(t);
        } catch (IOException e) {
            throw new OtwException(path + " did not return JSON");
        }
    }

    /** A download. gzip bodies without a Content-Encoding header are inflated; an HTML page is refused. */
    public byte[] getBytes(String path, String accept, CallPriority prio) {
        OtwTransport.Response r = exchange("GET", path, null, null, false, accept, prio, true);
        byte[] body = r.body;
        if (body.length > 2 && (body[0] & 0xff) == 0x1f && (body[1] & 0xff) == 0x8b) {
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
                body = in.readAllBytes();
            } catch (IOException e) {
                throw new OtwException(path + ": bad gzip body");
            }
        }
        String head = new String(body, 0, Math.min(body.length, 512), java.nio.charset.StandardCharsets.UTF_8).stripLeading();
        if (head.startsWith("<") || (r.contentType.toLowerCase().contains("text/html") && !head.startsWith("{") && !head.startsWith("["))) {
            String why = OtwForms.pageError(new String(body, java.nio.charset.StandardCharsets.UTF_8));
            throw new OtwException(path + " returned HTML, not a download" + (why == null ? "" : ": " + why));
        }
        return body;
    }

    /** The CSRF value of the page at {@code path}, cached for the session. Form posts must use the token from their own page load instead. */
    public String csrf(String path, CallPriority prio) {
        String c = csrf;
        if (c != null) {
            return c;
        }
        String found = OtwForms.csrf(page(path, prio));
        if (found == null) {
            throw new OtwException("csrf_token not found");
        }
        csrf = found;
        return found;
    }

    /** Keeps the session alive; the portal answers {@code OK} while it is. */
    public boolean ping() {
        return "OK".equals(page("/user/ping", CallPriority.REGISTRATIONS).trim());
    }

    // ---------------------------------------------------------------- writes

    /**
     * Port of {@code submit}: GET the page (or reuse {@code page}), take the form whose action matches, drop and change fields, add the
     * extra pairs, POST to the form's action. A page error ({@code alert-danger} or a field error) raises. The POST is never retried.
     *
     * @param changes a value replaces every pair of that name; a null value removes it; a list adds one pair per item
     * @param drop    names to remove before the changes are applied (may be null)
     */
    public Submitted submit(String pagePath, String actionRegex, Map<String, ?> changes, Predicate<String> drop, List<String[]> extra, String page,
            CallPriority prio) {
        String html = page != null ? page : page(pagePath, prio);
        OtwForms.Form form = OtwForms.find(html, actionRegex);
        return post(form, changes, drop, extra, prio);
    }

    /** POSTs an already parsed form with the same change rules as {@link #submit}. */
    public Submitted post(OtwForms.Form form, Map<String, ?> changes, Predicate<String> drop, List<String[]> extra, CallPriority prio) {
        List<String[]> pairs = form.pairs();
        if (drop != null) {
            pairs.removeIf(p -> drop.test(p[0]));
        }
        if (changes != null) {
            for (Map.Entry<String, ?> e : changes.entrySet()) {
                pairs.removeIf(p -> p[0].equals(e.getKey()));
                Object v = e.getValue();
                if (v == null) {
                    continue;
                }
                if (v instanceof Iterable) {
                    for (Object item : (Iterable<?>) v) {
                        pairs.add(new String[] {e.getKey(), String.valueOf(item)});
                    }
                } else {
                    pairs.add(new String[] {e.getKey(), String.valueOf(v)});
                }
            }
        }
        if (extra != null) {
            pairs.addAll(extra);
        }
        return send(form.action, pairs, prio);
    }

    /** POSTs raw pairs. Never retried. Used by the billable confirm steps, which must not be re-sent blind. */
    public Submitted send(String action, List<String[]> pairs, CallPriority prio) {
        OtwTransport.Response r = exchange("POST", action, null, pairs, false, null, prio, false);
        String text = r.text();
        OtwForms.Flash fl = OtwForms.flash(text);
        if (!fl.error.isEmpty()) {
            throw new OtwException(String.join("; ", fl.error));
        }
        return new Submitted(r.finalPath, fl, text);
    }

    // ---------------------------------------------------------------- login

    private void ensureLoggedIn(CallPriority prio) {
        if (!loggedIn) {
            login(prio);
        }
    }

    /** Establishes the session. Capped by {@code voice.otw.login.max.per.hour} and stopped after three consecutive failures. */
    public void login(CallPriority prio) {
        lock.lock();
        try {
            long now = clock.getAsLong();
            while (!logins.isEmpty() && now - logins.peekFirst() > 3_600_000L) {
                logins.pollFirst();
            }
            if (loginFailures >= MAX_CONSECUTIVE_LOGIN_FAILURES) {
                String why = "OTW login stopped after " + loginFailures + " consecutive failures; fix the provider credentials and test it";
                if (listener != null) {
                    listener.loginLocked(why);
                }
                throw new OtwException(why);
            }
            if (logins.size() >= Math.max(1, cfg.maxLoginsPerHour.getAsInt())) {
                String why = "OTW login limit reached (" + cfg.maxLoginsPerHour.getAsInt() + " per hour)";
                if (listener != null) {
                    listener.loginLocked(why);
                }
                throw new OtwException(why);
            }
            logins.addLast(now);
            expire();
            OtwTransport.Response lp = once("GET", "/login", null, null, false, null, prio);
            if (lp.status < 200 || lp.status >= 300) {
                throw new OtwException("GET /login -> HTTP " + lp.status);
            }
            String token = OtwForms.csrf(lp.text());
            if (token == null) {
                throw new OtwException("csrf_token not found on the login page");
            }
            List<String[]> f = new ArrayList<>();
            f.add(new String[] {"csrf_token", token});
            f.add(new String[] {"username", cfg.username});
            f.add(new String[] {"password", cfg.password});
            OtwTransport.Response lr = once("POST", "/login", null, f, false, null, prio);
            if ("/login".equals(lr.finalPath)) {
                loginFailures++;
                OtwForms.Flash fl = OtwForms.flash(lr.text());
                throw new OtwException("login failed: " + (fl.error.isEmpty() ? "unknown" : String.join("; ", fl.error)));
            }
            if (lr.finalPath != null && lr.finalPath.contains("/change_company")) {
                chooseAccount(prio);
            }
            loggedIn = true;
            Whoami w;
            try {
                w = whoamiLocked(prio);
            } catch (RuntimeException e) {
                loggedIn = false;
                throw e;
            }
            String problem = accountProblem(w);
            if (problem != null) {
                loggedIn = false;
                throw new OtwException(problem);
            }
            loginFailures = 0;
            who = w;
            if (listener != null) {
                listener.loginOk();
            }
        } finally {
            lock.unlock();
        }
    }

    private void chooseAccount(CallPriority prio) {
        if (cfg.accountRef == null || cfg.accountRef.isEmpty()) {
            throw new OtwException("multiple accounts: the provider needs an account reference");
        }
        OtwTransport.Response p = once("GET", "/change_company", null, null, false, null, prio);
        String token = OtwForms.csrf(p.text());
        if (token == null) {
            throw new OtwException("csrf_token not found on /change_company");
        }
        List<String[]> f = new ArrayList<>();
        f.add(new String[] {"csrf_token", token});
        f.add(new String[] {"company_changer", cfg.accountRef});
        once("POST", "/change_company", null, f, false, null, prio);
    }

    private String accountProblem(Whoami w) {
        if (w.viewing != null && cfg.accountRef != null && !w.viewing.contains(cfg.accountRef)) {
            return "OTW session is viewing the wrong account (expected " + cfg.accountRef + ")";
        }
        if (cfg.netsipAccount != null && !cfg.netsipAccount.isEmpty() && !cfg.netsipAccount.equals(w.netsipAccount)) {
            return "OTW session is on NetSIP account " + w.netsipAccount + ", expected " + cfg.netsipAccount;
        }
        return null;
    }

    private Whoami whoamiLocked(CallPriority prio) {
        OtwTransport.Response d = once("GET", "/accounts/details", null, null, false, null, prio);
        Matcher m = VIEWING.matcher(d.text());
        String viewing = m.find() ? OtwForms.unescape(m.group(1)).trim() : null;
        OtwTransport.Response t = once("GET", "/voice/sip_trunks", null, null, false, null, prio);
        String trunkPage = t.text();
        Matcher n = NETSIP.matcher(trunkPage);
        // the trunk page carries the CSRF token in its DataTables script; keep it so the registration poll needs no extra GET
        String c = OtwForms.csrf(trunkPage);
        if (c != null) {
            csrf = c;
        }
        return new Whoami(viewing, n.find() ? n.group(1) : null);
    }

    /** The account the session is on, from the login-time check. Logs in if needed. */
    public Whoami whoami(CallPriority prio) {
        lock.lock();
        try {
            ensureLoggedIn(prio);
            return who;
        } finally {
            lock.unlock();
        }
    }

    public String accountRef() {
        return cfg.accountRef;
    }

    public boolean isLoggedIn() {
        return loggedIn;
    }

    public Instant lastLoginAttempt() {
        Long l = logins.peekLast();
        return l == null ? null : Instant.ofEpochMilli(l);
    }

    /** Clears the failure latch after an admin fixed the credentials. */
    public void reset() {
        lock.lock();
        try {
            loginFailures = 0;
            expire();
        } finally {
            lock.unlock();
        }
    }

    /** Convenience for the {@code registrations} stream: {@code netsip_account} + the cached token. */
    public Map<String, String> registrationForm(CallPriority prio) {
        Whoami w = whoami(prio);
        Map<String, String> m = new LinkedHashMap<>();
        m.put("netsip_account", w.netsipAccount);
        m.put("csrf_token", csrf("/voice/sip_trunks", prio));
        return m;
    }
}
