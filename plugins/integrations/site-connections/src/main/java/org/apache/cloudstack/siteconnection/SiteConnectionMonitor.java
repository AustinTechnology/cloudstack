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
package org.apache.cloudstack.siteconnection;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.siteconnection.SiteConnectionStore.Maintenance;
import org.apache.cloudstack.siteconnection.SiteConnectionStore.State;
import org.apache.cloudstack.siteconnection.driver.Outage;
import org.apache.cloudstack.siteconnection.driver.SiteConnectionDriver;
import org.apache.cloudstack.siteconnection.driver.UsageDay;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * One pass of live monitoring: ICMP reachability, carrier session checks, carrier outages and maintenance,
 * daily usage and recurring diagnostics. Runs on one management server at a time (global lock in the manager).
 *
 * State rules:
 * - Maintenance: a carrier outage or scheduled window covers now (alerts are silenced).
 * - Down: the carrier reports the session down.
 * - Issue: ping has answered within the last week but now fails repeatedly, while the carrier has not said down.
 * - Connected: the carrier reports the session up, or ping answers.
 * - Unknown: no evidence yet. Inactive: the carrier status is not active.
 */
public class SiteConnectionMonitor {
    private static final Logger LOG = LogManager.getLogger(SiteConnectionMonitor.class);
    private static final Pattern RTT = Pattern.compile("= [0-9.]+/([0-9.]+)/");
    private static final Pattern LOSS = Pattern.compile("([0-9.]+)% packet loss");
    static final int PING_FAILURES_FOR_ISSUE = 3;
    static final long WEEK_MS = 7L * 24 * 3600 * 1000;

    private final SiteConnectionManagerImpl mgr;
    private final SiteConnectionStore store;
    private final ExecutorService pingPool;
    private final ExecutorService schedulePool;
    private Date lastPurge;

    SiteConnectionMonitor(SiteConnectionManagerImpl mgr, SiteConnectionStore store, ExecutorService pingPool, ExecutorService schedulePool) {
        this.mgr = mgr;
        this.store = store;
        this.pingPool = pingPool;
        this.schedulePool = schedulePool;
    }

    void tick() {
        Date now = new Date();
        List<SiteConnectionVO> conns = mgr.activeConnections();
        List<Long> ids = new ArrayList<>();
        for (SiteConnectionVO c : conns) {
            ids.add(c.getId());
        }
        Map<Long, State> states = store.states(ids);
        Map<Long, List<Maintenance>> maint = new HashMap<>();
        for (Maintenance m : store.maintenance(null, now, false)) {
            maint.computeIfAbsent(m.connectionId, k -> new ArrayList<>()).add(m);
        }

        // 1. pings, in parallel
        long pingEvery = Math.max(30, mgr.pingIntervalSeconds()) * 1000L;
        Map<Long, Future<double[]>> pings = new LinkedHashMap<>();
        for (SiteConnectionVO c : conns) {
            State st = states.computeIfAbsent(c.getId(), k -> {
                State s = new State();
                s.connectionId = k;
                return s;
            });
            String target = StringUtils.defaultIfBlank(st.pingTarget, mgr.defaultPingTarget(c));
            if (pingEvery > 0 && target != null && "active".equalsIgnoreCase(c.getStatus())
                    && (st.lastPing == null || now.getTime() - st.lastPing.getTime() >= pingEvery - 5000)) {
                pings.put(c.getId(), pingPool.submit(() -> ping(target)));
            }
        }
        for (Map.Entry<Long, Future<double[]>> e : pings.entrySet()) {
            State st = states.get(e.getKey());
            double[] r;
            try {
                r = e.getValue().get(30, TimeUnit.SECONDS);
            } catch (Exception ex) {
                r = null;
            }
            st.lastPing = now;
            if (r != null && r[1] < 100) {
                st.pingOk = true;
                st.pingRttMs = r[0];
                st.pingFailures = 0;
                st.lastPingOk = now;
            } else {
                st.pingOk = false;
                st.pingRttMs = null;
                st.pingFailures++;
            }
            Map<String, Double> sample = new LinkedHashMap<>();
            sample.put("ping_rtt_ms", st.pingOk ? st.pingRttMs : null);
            sample.put("ping_loss_pct", r == null ? 100.0 : r[1]);
            store.addSamples(e.getKey(), now, sample);
        }

        // 2. carrier session, outages, usage; then state. Every carrier call takes a slot from the provider's per-minute budget, which
        // address lookups (Voice emergency locations) share and take first; what does not fit waits for the next pass.
        List<SiteConnectionVO> ordered = new ArrayList<>(conns);
        ordered.sort(java.util.Comparator.comparing((SiteConnectionVO c) -> {
            State s = states.get(c.getId());
            return s == null || s.lastSessionCheck == null ? 0L : s.lastSessionCheck.getTime();
        }));
        for (SiteConnectionVO c : ordered) {
            State st = states.get(c.getId());
            SiteConnectionProviderVO p = mgr.providerFor(c);
            if (p == null || !p.isEnabled()) {
                continue;
            }
            SiteConnectionDriver d = mgr.driverFor(p);
            boolean active = "active".equalsIgnoreCase(c.getStatus());
            if (active && !d.supportsSessionCheck(c)) {
                st.sessionConnected = null;
            } else if (active) {
                long every = (st.preferPing && Boolean.TRUE.equals(st.pingOk) ? mgr.sessionIntervalPreferPingSeconds() : mgr.sessionIntervalSeconds()) * 1000L;
                boolean suspicious = st.pingFailures > 0 && (st.lastSessionCheck == null || now.getTime() - st.lastSessionCheck.getTime() > 60_000);
                if (every > 0 && (st.lastSessionCheck == null || now.getTime() - st.lastSessionCheck.getTime() >= every - 5000 || suspicious)
                        && mgr.tryCarrierCall(p.getId(), false)) {
                    try {
                        Boolean up = d.checkSession(p, c);
                        st.lastSessionCheck = now;
                        if (up != null) {
                            st.sessionConnected = up;
                        }
                        if (Boolean.TRUE.equals(up)) {
                            st.lastConnected = now;
                        }
                    } catch (RuntimeException ex) {
                        LOG.debug("Session check of {} failed: {}", c, ex.getMessage());
                    }
                }
            }
            if ((st.lastOutageCheck == null || now.getTime() - st.lastOutageCheck.getTime() >= mgr.outageIntervalSeconds() * 1000L)
                    && mgr.tryCarrierCall(p.getId(), false)) {
                try {
                    syncOutages(c, d.listOutages(p, c), now);
                    st.lastOutageCheck = now;
                    List<Maintenance> fresh = new ArrayList<>();
                    for (Maintenance m : store.maintenance(c.getId(), now, false)) {
                        fresh.add(m);
                    }
                    maint.put(c.getId(), fresh);
                } catch (RuntimeException ex) {
                    LOG.debug("Outage check of {} failed: {}", c, ex.getMessage());
                }
            }
            if ((st.lastUsageCheck == null || now.getTime() - st.lastUsageCheck.getTime() >= 6 * 3600_000L) && mgr.tryCarrierCall(p.getId(), false)) {
                try {
                    syncUsage(c, d, p, now);
                    st.lastUsageCheck = now;
                } catch (RuntimeException ex) {
                    LOG.debug("Usage read of {} failed: {}", c, ex.getMessage());
                }
            }
            evaluate(c, st, maint.getOrDefault(c.getId(), List.of()), now);
            store.saveState(st);
        }

        // 3. recurring diagnostics
        for (SiteConnectionStore.Schedule s : store.dueSchedules(now)) {
            long next = Math.max(now.getTime(), s.nextRun.getTime() + s.intervalHours * 3600_000L);
            while (next <= now.getTime()) {
                next += s.intervalHours * 3600_000L;
            }
            s.nextRun = new Date(next);
            s.lastRun = now;
            store.updateSchedule(s);
            schedulePool.submit(new org.apache.cloudstack.managed.context.ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    mgr.runScheduled(s);
                }
            });
        }

        // 4. retention
        if (lastPurge == null || now.getTime() - lastPurge.getTime() > 24 * 3600_000L) {
            lastPurge = now;
            store.purgeSamples("ping_", new Date(now.getTime() - 31L * 24 * 3600_000L));
            store.purgeSamples("", new Date(now.getTime() - 400L * 24 * 3600_000L));
        }
    }

    void evaluate(SiteConnectionVO c, State st, List<Maintenance> maint, Date now) {
        String previous = st.state;
        String state;
        String reason;
        Maintenance window = null;
        for (Maintenance m : maint) {
            boolean started = m.start == null || !m.start.after(now);
            boolean notEnded = m.end == null || m.end.after(now);
            if (started && notEnded) {
                window = m;
                break;
            }
        }
        boolean pingFailing = Boolean.FALSE.equals(st.pingOk) && st.pingFailures >= PING_FAILURES_FOR_ISSUE
                && st.lastPingOk != null && now.getTime() - st.lastPingOk.getTime() < WEEK_MS;
        if (!"active".equalsIgnoreCase(c.getStatus())) {
            state = "Inactive";
            reason = "Carrier status is " + c.getStatus();
        } else if (window != null) {
            state = "Maintenance";
            reason = window.kind + ": " + StringUtils.defaultString(window.title) + (window.end != null ? " until " + SiteConnectionManagerImpl.awst(window.end) : "");
        } else if (Boolean.FALSE.equals(st.sessionConnected)) {
            state = "Down";
            reason = "The carrier reports the session disconnected" + (st.lastConnected != null ? " (last connected " + SiteConnectionManagerImpl.awst(st.lastConnected) + ")" : "");
        } else if (pingFailing) {
            state = "Issue";
            reason = "No ping reply from " + (StringUtils.isNotBlank(st.pingTarget) ? st.pingTarget : mgr.defaultPingTarget(c)) + " for " + st.pingFailures + " checks; it last answered " + SiteConnectionManagerImpl.awst(st.lastPingOk)
                    + (Boolean.TRUE.equals(st.sessionConnected) ? ". The carrier still reports the session up" : "");
        } else if (Boolean.TRUE.equals(st.sessionConnected) || Boolean.TRUE.equals(st.pingOk)) {
            state = "Connected";
            reason = Boolean.TRUE.equals(st.sessionConnected) ? "The carrier reports the session up" : "Answers ping";
        } else if (st.sessionConnected == null && Boolean.FALSE.equals(st.pingOk)) {
            state = "Unknown";
            reason = "The carrier does not report a session for this service and it does not answer ping from the management server";
        } else {
            state = "Unknown";
            reason = "No session or ping result yet";
        }
        st.reason = reason;
        if (!state.equals(previous)) {
            st.state = state;
            st.changed = now;
            if (previous != null && !"Unknown".equals(previous)) {
                mgr.stateChanged(c, previous, state, reason);
            }
        }
    }

    private void syncOutages(SiteConnectionVO c, List<Outage> outages, Date now) {
        for (Outage o : outages) {
            Maintenance m = new Maintenance();
            m.connectionId = c.getId();
            m.externalKey = StringUtils.abbreviate(o.key, 250);
            m.kind = o.kind;
            m.title = StringUtils.abbreviate(o.title, 250);
            m.summary = StringUtils.abbreviate(o.summary, 2000);
            m.status = StringUtils.abbreviate(o.status, 60);
            m.start = o.start;
            m.end = o.end;
            boolean isNew = store.upsertMaintenance(m);
            if (isNew) {
                LOG.info("New carrier {} for {}: {} {} - {}", o.kind, c, o.title, o.start, o.end);
                store.addEvent(c.getId(), "Maintenance", o.kind + ": " + StringUtils.defaultString(o.title)
                        + (o.start != null ? " from " + SiteConnectionManagerImpl.awst(o.start) : "")
                        + (o.end != null ? " to " + SiteConnectionManagerImpl.awst(o.end) : ""), null);
            }
        }
        store.retireMaintenance(c.getId(), new Date(now.getTime() - 1000));
        for (Maintenance m : store.maintenance(c.getId(), now, false)) {
            if ("Scheduled".equals(m.kind) && m.notified == null && (m.start == null || m.start.after(now))) {
                if (mgr.notifyMaintenance(c, m)) {
                    store.markNotified(m.id);
                    store.addEvent(c.getId(), "Notification", "Emailed the customer about " + StringUtils.defaultString(m.title)
                            + (m.start != null ? " on " + SiteConnectionManagerImpl.awst(m.start) : ""), null);
                }
            }
        }
    }

    private void syncUsage(SiteConnectionVO c, SiteConnectionDriver d, SiteConnectionProviderVO p, Date now) {
        List<UsageDay> days = new ArrayList<>(d.listUsage(p, c, now));
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Australia/Perth"));
        if (today.getDayOfMonth() <= 2) {
            days.addAll(d.listUsage(p, c, new Date(now.getTime() - 5L * 24 * 3600_000L)));
        }
        for (UsageDay u : days) {
            store.saveUsage(c.getId(), u.day, u.download, u.upload);
        }
    }

    /** Returns {avg rtt ms, loss %}, or null if ping could not run. */
    static double[] ping(String target) {
        String host = target.contains("/") ? target.substring(0, target.indexOf('/')) : target;
        List<String> cmd = new ArrayList<>(List.of("ping", "-n", "-q", "-c", "3", "-W", "2"));
        if (host.contains(":")) {
            cmd.add(1, "-6");
        }
        cmd.add(host);
        try {
            Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    out.append(line).append('\n');
                }
            }
            if (!proc.waitFor(15, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                return null;
            }
            Matcher loss = LOSS.matcher(out);
            if (!loss.find()) {
                return null;
            }
            double lossPct = Double.parseDouble(loss.group(1));
            Matcher rtt = RTT.matcher(out);
            return new double[] {rtt.find() ? Double.parseDouble(rtt.group(1)) : -1, lossPct};
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
