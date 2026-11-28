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
package org.apache.cloudstack.halopsa.tickets;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.SyncContext;
import org.apache.cloudstack.halopsa.tickets.engine.Ports;
import org.apache.cloudstack.halopsa.tickets.engine.RuleEngine;
import org.apache.cloudstack.halopsa.tickets.halo.HaloTicketOps;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.source.AlertSource;
import org.apache.cloudstack.halopsa.tickets.store.RuleStore;
import org.apache.cloudstack.halopsa.tickets.store.SeedRules;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The two streams of the tickets lane. {@code halo.tickets.alerts} (every {@code halopsa.tickets.alert.tick}) reads new alert and event rows past a
 * persisted id watermark, feeds the rule engine, runs the state probes and retries unconfirmed creates. {@code halo.tickets.open} (every
 * {@code halopsa.poll.tickets.interval}) re-reads open Halo tickets and notes the ones closed in Halo (inbound status by poll, DESIGN section 5.1).
 */
public class TicketMonitor {
    private static final Logger LOG = LogManager.getLogger(TicketMonitor.class);
    public static final String ALERT_STREAM = "halo.tickets.alerts";
    public static final String POLL_STREAM = "halo.tickets.open";
    static final int BATCH = 500;
    static final int POLL_PER_CYCLE = 25;
    static final long RETENTION_DAYS = 90;

    private final AlertSource source;
    private final RuleStore rules;
    private final RuleEngine engine;
    private final Ports.Probe probe;
    private final FeatureModes modes;
    private final HaloMetrics metrics;
    private final HaloClient client;
    private final Ports.History history;
    private final Ports.Targets targets;
    private final Instant started;
    private final java.util.function.IntSupplier graceSeconds;
    private Instant lastPurge = Instant.EPOCH;

    public TicketMonitor(AlertSource source, RuleStore rules, RuleEngine engine, Ports.Probe probe, Ports.Targets targets, FeatureModes modes, HaloMetrics metrics,
            HaloClient client, Ports.History history, Instant started, java.util.function.IntSupplier graceSeconds) {
        this.source = source;
        this.rules = rules;
        this.engine = engine;
        this.probe = probe;
        this.targets = targets;
        this.modes = modes;
        this.metrics = metrics;
        this.client = client;
        this.history = history;
        this.started = started;
        this.graceSeconds = graceSeconds;
    }

    /** "a=<alert id>;e=<event id>". */
    static long part(String cursor, String name) {
        if (cursor != null) {
            for (String p : cursor.split(";")) {
                if (p.startsWith(name + "=")) {
                    try {
                        return Long.parseLong(p.substring(name.length() + 1));
                    } catch (NumberFormatException e) {
                        return -1;
                    }
                }
            }
        }
        return -1;
    }

    public void alertTick(SyncContext ctx) {
        Mode mode = modes.modeFor(Feature.TICKETS);
        long a = part(ctx.cursor(), "a");
        long e = part(ctx.cursor(), "e");
        Instant cutoff = started.minusSeconds(graceSeconds.getAsInt());
        if (mode == Mode.OFF) {
            // While off nothing is evaluated; the watermark follows the tables so that switching on later does not replay what accumulated meanwhile.
            ctx.setCursor("a=" + source.maxAlertId() + ";e=" + source.maxEventId());
            return;
        }
        if (a < 0) {
            a = source.maxAlertIdBefore(cutoff);
        }
        if (e < 0) {
            e = source.maxEventIdBefore(cutoff);
        }
        List<String> errors = new ArrayList<>();
        List<Rule> all = rules.loadAll(errors);
        for (String err : errors) {
            LOG.warn("HaloPSA alert rule skipped: {}", err);
        }
        engine.beginTick();
        for (Signal s : source.alertsAfter(a, BATCH)) {
            engine.handle(all, s);
            a = Long.parseLong(s.getSourceId());
        }
        // The event query returns only error rows, so when it is not full the watermark jumps to the newest event id read before it ran.
        long newestEvent = source.maxEventId();
        List<Signal> events = source.eventsAfter(e, BATCH);
        for (Signal s : events) {
            engine.handle(all, s);
            e = Long.parseLong(s.getSourceId());
        }
        if (events.size() < BATCH) {
            e = Math.max(e, newestEvent);
        }
        engine.runProbes(all, probe);
        if (mode == Mode.LIVE) {
            engine.retryPending(all);
        }
        Rule flood = null;
        for (Rule r : all) {
            if (SeedRules.FLOOD_RULE.equals(r.getName())) {
                flood = r;
            }
        }
        if (flood != null) {
            engine.endTick(flood, targets.resolve(flood, new Signal("plugin", null, "FLOOD", null, null, Instant.now())));
        }
        ctx.setCursor("a=" + a + ";e=" + e);
        openGauge();
        purge();
    }

    private void openGauge() {
        Row r = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.halo_ticket_link WHERE state = 'open'");
        metrics.gauge("halopsa_ticket_links_open", r == null ? 0 : r.lng("n", 0));
    }

    private void purge() {
        Instant now = Instant.now();
        if (lastPurge.plus(Duration.ofHours(1)).isBefore(now)) {
            HaloDb.update("DELETE FROM cloud.halo_signal WHERE created < ?", now.minus(Duration.ofDays(RETENTION_DAYS)));
            lastPurge = now;
        }
    }

    public void pollOpen(SyncContext ctx) {
        if (modes.modeFor(Feature.TICKETS) == Mode.OFF || !client.isConfigured()) {
            return;
        }
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_ticket_link WHERE state = 'open' AND halo_ticket_id IS NOT NULL ORDER BY last_polled IS NULL DESC, last_polled LIMIT ?", POLL_PER_CYCLE)) {
            long id = r.lng("halo_ticket_id", 0);
            JsonNode t = client.getById("Tickets", id, null, CallClass.POLL);
            Instant now = Instant.now();
            boolean closed = t == null || HaloTicketOps.isClosed(t);
            Long status = t == null ? null : HaloJson.idOrNull(t, "status_id");
            HaloDb.update("UPDATE cloud.halo_ticket_link SET last_polled = ?, halo_status_id = ?, state = ?, resolved = COALESCE(resolved, ?) WHERE id = ?", now, status,
                    closed ? Link.CLOSED_IN_HALO : Link.OPEN, closed ? now : null, r.lng("id", 0));
            if (closed) {
                Link link = new Link().setId(r.lng("id", 0)).setDedupeKey(r.str("dedupe_key")).setHaloTicketId(id).setResourceType(r.str("resource_type")).setResourceUuid(r.str("resource_uuid"));
                history.record(link, "TicketClosed", t == null ? "The ticket no longer exists in Halo" : "The ticket was closed in Halo");
                metrics.counter("halopsa_ticket_closed_in_halo_total", 1);
            }
        }
    }
}
