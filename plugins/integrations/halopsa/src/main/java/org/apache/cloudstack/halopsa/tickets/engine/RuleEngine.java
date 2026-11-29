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
package org.apache.cloudstack.halopsa.tickets.engine;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.CreateResult;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.History;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.LinkStore;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.Maintenance;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.Probe;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.ResolveResult;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.Targets;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.TicketOps;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Outcome;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Turns signals into tickets (DESIGN section 8). Pure logic over {@link Ports}: first matching enabled rule wins; a recovery signal resolves the
 * open ticket; a fault is dropped while starting up or in maintenance, correlated into an open ticket of the same key (update, never duplicate),
 * held back by flood control, or raises a new ticket. Not thread safe: one tick at a time (the stream is single-threaded).
 */
public class RuleEngine {
    private static final Logger LOG = LogManager.getLogger(RuleEngine.class);

    /** Limits and switches read afresh each tick. */
    public interface Settings {
        int maxPerTick();

        int maxPerClientHour();

        /** Fault signals created before this instant are watermarked {@code suppressed_startup}. */
        Instant startupCutoff();
    }

    private final LinkStore links;
    private final Targets targets;
    private final Maintenance maintenance;
    private final TicketOps ops;
    private final History history;
    private final Settings settings;
    private final HaloMetrics metrics;
    private final Supplier<Instant> clock;

    private int createdThisTick;
    private int floodSuppressed;

    public RuleEngine(LinkStore links, Targets targets, Maintenance maintenance, TicketOps ops, History history, Settings settings, HaloMetrics metrics, Supplier<Instant> clock) {
        this.links = links;
        this.targets = targets;
        this.maintenance = maintenance;
        this.ops = ops;
        this.history = history;
        this.settings = settings;
        this.metrics = metrics;
        this.clock = clock;
    }

    public void beginTick() {
        createdThisTick = 0;
        floodSuppressed = 0;
    }

    /** Finds the first enabled rule matching the signal, in the order given (rules are sorted by {@code priority_order}). */
    public static Optional<Rule> firstMatch(List<Rule> rules, Signal s) {
        for (Rule r : rules) {
            if (r.matches(s)) {
                return Optional.of(r);
            }
        }
        return Optional.empty();
    }

    /** Evaluates one signal and records the outcome. Returns the outcome (also for {@code unmatched}, which is only counted). */
    public Outcome handle(List<Rule> rules, Signal s) {
        Instant now = clock.get();
        Optional<Rule> match = firstMatch(rules, s);
        if (!match.isPresent()) {
            count(Outcome.unmatched);
            return Outcome.unmatched;
        }
        Rule rule = match.get();
        targets.enrich(rule, s);
        String key = Keys.dedupeKey(rule, s);
        if (rule.isRecoverySignal(s)) {
            return finish(s, key, rule, recoverFromSignal(rule, s, key, now), "recovery signal", now);
        }
        if (s.getCreated() != null && s.getCreated().isBefore(settings.startupCutoff())) {
            return finish(s, key, rule, Outcome.suppressed_startup, "older than the start-up grace", now);
        }
        if (maintenance.active(s, now)) {
            return finish(s, key, rule, Outcome.suppressed_maintenance, "maintenance", now);
        }
        Target target = targets.resolve(rule, s);
        if (!target.isResolved()) {
            return finish(s, key, rule, Outcome.unmapped, target.getReason(), now);
        }
        Link open = links.findOpen(key);
        if (open != null) {
            Instant seen = open.getLastSeen() == null ? open.getFirstSeen() : open.getLastSeen();
            if (!seen.plusSeconds(rule.getCorrelateWindowSeconds()).isBefore(s.getCreated() == null ? now : s.getCreated())) {
                return finish(s, key, rule, correlate(rule, open, s, now), "open ticket for the same key", now);
            }
            open.setState(Link.EXPIRED);
            links.update(open);
            history.record(open, "TicketExpired", "No signal within the correlation window; a new ticket follows");
        }
        // Internal infrastructure rules (client resolution INTERNAL) are exempt from the per-client hourly cap, which would hide a genuine
        // multi-host incident behind client 12; the per-tick cap and dedupe still bound them.
        boolean clientHourFull = rule.getClientResolution() != Rule.Resolution.INTERNAL
                && links.countCreatedSince(target.getClientId(), now.minus(Duration.ofHours(1))) >= settings.maxPerClientHour();
        if (createdThisTick >= settings.maxPerTick() || clientHourFull) {
            floodSuppressed++;
            return finish(s, key, rule, Outcome.suppressed_flood, "flood control", now);
        }
        return finish(s, key, rule, create(rule, target, s, key, now), null, now);
    }

    private Outcome create(Rule rule, Target target, Signal s, String key, Instant now) {
        boolean visible = rule.isCustomerVisible() && target.isCustomerAllowed();
        String summary = TicketText.summary(rule, s);
        CreateResult r = ops.create(rule, target, s, key, summary, TicketText.details(rule, s, s.getCreated() == null ? now : s.getCreated()), visible);
        Link l = new Link().setDedupeKey(key).setHaloClientId(target.getClientId()).setRuleId(rule.getId()).setOrigin("alert")
                .setResourceType(resourceType(s.getEntityType())).setResourceUuid(s.getEntityUuid()).setCustomerVisible(visible).setSummary(summary)
                .setFirstSeen(s.getCreated() == null ? now : s.getCreated()).setLastSeen(s.getCreated() == null ? now : s.getCreated())
                .setHaloTicketId(r.getTicketId()).setCreateAttempts(1);
        links.insert(l);
        createdThisTick++;
        if (metrics != null) {
            metrics.counter("halopsa_tickets_raised_total", 1, "mode", r.getKind() == CreateResult.Kind.DRY_RUN ? "dryrun" : "live");
        }
        history.record(l, "TicketRaised", r.getKind() == CreateResult.Kind.DRY_RUN ? "Would raise: " + summary : r.getKind() == CreateResult.Kind.PENDING ? "Create not confirmed yet: " + r.getMessage() : "Raised Halo ticket " + r.getTicketId() + ": " + summary);
        return r.getKind() == CreateResult.Kind.DRY_RUN ? Outcome.dry_run : Outcome.ticketed;
    }

    private Outcome correlate(Rule rule, Link open, Signal s, Instant now) {
        open.setOccurrenceCount(open.getOccurrenceCount() + 1);
        Instant at = s.getCreated() == null ? now : s.getCreated();
        if (open.getLastSeen() == null || at.isAfter(open.getLastSeen())) {
            open.setLastSeen(at);
        }
        open.setResolved(null);
        boolean due = open.getLastNote() == null || !open.getLastNote().plusSeconds(rule.getReoccurNoteIntervalSeconds()).isAfter(now);
        if (due) {
            ops.addNote(open, "Re-occurred " + open.getOccurrenceCount() + " times since " + open.getFirstSeen() + " (latest: " + s.getSubject() + ")", false);
            open.setLastNote(now);
        }
        links.update(open);
        return Outcome.correlated;
    }

    private Outcome recoverFromSignal(Rule rule, Signal s, String key, Instant now) {
        Link open = links.findOpen(key);
        if (open == null || open.getResolved() != null) {
            return Outcome.unmatched;
        }
        return recover(rule, open, "Recovered at " + (s.getCreated() == null ? now : s.getCreated()) + ": " + s.getSubject()) ? Outcome.resolved : Outcome.unmatched;
    }

    /** Resolves (or, when the rule does not auto-resolve or somebody worked the ticket, notes) one open link. Returns true when the link was dealt with. */
    private boolean recover(Rule rule, Link link, String reason) {
        Instant now = clock.get();
        if (!rule.isAutoResolve()) {
            ops.addNote(link, reason, false);
            link.setResolved(now);
            links.update(link);
            history.record(link, "TicketRecovered", "Recovered, rule does not auto-resolve: " + reason);
            return true;
        }
        ResolveResult r = ops.resolve(link, rule, reason);
        switch (r) {
            case RESOLVED:
            case DRY_RUN:
                link.setState(Link.RESOLVED_BY_PLUGIN).setResolved(now);
                break;
            case CLOSED_IN_HALO:
                link.setState(Link.CLOSED_IN_HALO).setResolved(now);
                break;
            case LEFT_OPEN_NOTED:
                link.setResolved(now);
                break;
            default:
                return false;
        }
        links.update(link);
        history.record(link, "TicketRecovered", r + ": " + reason);
        return true;
    }

    /** State-based recovery: asks the probe about every open, not yet recovered link whose rule has one. */
    public int runProbes(List<Rule> rules, Probe probe) {
        int n = 0;
        for (Link l : links.openLinks()) {
            if (l.getResolved() != null || l.getRuleId() == null) {
                continue;
            }
            Rule rule = null;
            for (Rule r : rules) {
                if (r.getId() == l.getRuleId()) {
                    rule = r;
                }
            }
            if (rule == null || !rule.hasProbe()) {
                continue;
            }
            Boolean ok;
            try {
                ok = probe.recovered(rule, l);
            } catch (RuntimeException e) {
                LOG.warn("Recovery probe failed for {}: {}", l.getDedupeKey(), e.getMessage());
                continue;
            }
            if (Boolean.TRUE.equals(ok) && recover(rule, l, "Recovered: the resource is healthy again")) {
                n++;
                count(Outcome.resolved);
            }
        }
        return n;
    }

    /** One internal ticket per hour (or a note on it) summarising the signals flood control held back. */
    public void endTick(Rule floodRule, Target internal) {
        if (floodSuppressed == 0 || floodRule == null || internal == null || !internal.isResolved()) {
            return;
        }
        Instant now = clock.get();
        String key = Keys.floodKey(now);
        Link l = links.findOpen(key);
        String text = "Austin Cloud alert flood: " + floodSuppressed + " signals suppressed in the latest evaluation";
        if (l == null) {
            Signal s = new Signal("plugin", null, "FLOOD", text, "Flood control held back signals; see the HaloPSA signal list.", now);
            CreateResult r = ops.create(floodRule, internal, s, key, text, TicketText.details(floodRule, s, now), false);
            links.insert(new Link().setDedupeKey(key).setHaloClientId(internal.getClientId()).setRuleId(floodRule.getId()).setOrigin("plugin").setSummary(text)
                    .setFirstSeen(now).setLastSeen(now).setHaloTicketId(r.getTicketId()).setOccurrenceCount(floodSuppressed).setCreateAttempts(1));
        } else {
            l.setOccurrenceCount(l.getOccurrenceCount() + floodSuppressed).setLastSeen(now).setLastNote(now);
            ops.addNote(l, floodSuppressed + " more signals suppressed (" + l.getOccurrenceCount() + " this hour)", false);
            links.update(l);
        }
    }

    static final int MAX_CREATE_ATTEMPTS = 5;

    /**
     * Retries creates that were not confirmed (the write came back unknown or rejected). The writer re-reads by the dedupe key first, so a ticket that
     * did get created is found and linked instead of duplicated. Only called in live mode; a dry-run link has no ticket by design.
     */
    public int retryPending(List<Rule> rules) {
        int n = 0;
        for (Link l : links.openLinks()) {
            if (l.getHaloTicketId() != null || l.getCreateAttempts() >= MAX_CREATE_ATTEMPTS || l.getRuleId() == null) {
                continue;
            }
            Rule rule = null;
            for (Rule r : rules) {
                if (r.getId() == l.getRuleId()) {
                    rule = r;
                }
            }
            if (rule == null) {
                continue;
            }
            Signal s = new Signal("retry", null, rule.getName(), l.getSummary(), null, l.getFirstSeen());
            Target t = new Target(l.getHaloClientId(), null, l.isCustomerVisible(), null);
            CreateResult r = ops.create(rule, t, s, l.getDedupeKey(), l.getSummary(), "<p>" + org.apache.commons.lang3.StringEscapeUtils.escapeHtml4(l.getSummary()) + "</p>", l.isCustomerVisible());
            l.setCreateAttempts(l.getCreateAttempts() + 1);
            if (r.getKind() == CreateResult.Kind.CREATED) {
                l.setHaloTicketId(r.getTicketId());
                history.record(l, "TicketRaised", "Raised Halo ticket " + r.getTicketId() + " on retry");
                n++;
            }
            links.update(l);
        }
        return n;
    }

    public int getFloodSuppressed() {
        return floodSuppressed;
    }

    private Outcome finish(Signal s, String key, Rule rule, Outcome o, String detail, Instant now) {
        links.recordSignal(s, key, rule, o, detail, now);
        count(o);
        return o;
    }

    private void count(Outcome o) {
        if (metrics != null) {
            metrics.counter("halopsa_signals_total", 1, "outcome", o.name());
        }
    }

    static String resourceType(String entityType) {
        if (entityType == null) {
            return null;
        }
        switch (entityType) {
            case "vm":
                return "VirtualMachine";
            case "host":
                return "Host";
            case "siteconnection":
                return "SiteConnection";
            default:
                return null;
        }
    }
}
