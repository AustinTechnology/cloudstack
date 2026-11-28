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

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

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

/** In-memory stand-ins for every port of the engine, with a settable clock and a record of what would be sent to Halo. */
public class FakeWorld implements LinkStore, Targets, Maintenance, TicketOps, History {
    public Instant now = Instant.parse("2026-11-29T00:00:00Z");
    public Instant startupCutoff = Instant.parse("2026-11-28T23:50:00Z");
    public int maxPerTick = 20;
    public int maxPerClientHour = 5;
    public boolean maintenance;
    public Target target = new Target(12L, null, false, null);
    public CreateResult.Kind createKind = CreateResult.Kind.CREATED;
    public ResolveResult resolveResult = ResolveResult.RESOLVED;
    public Boolean probeAnswer;

    public final List<Link> links = new ArrayList<>();
    public final List<String> created = new ArrayList<>();
    public final List<String> notes = new ArrayList<>();
    public final List<String> resolved = new ArrayList<>();
    public final List<String> history = new ArrayList<>();
    public final Map<Outcome, Integer> outcomes = new HashMap<>();
    private final AtomicLong ids = new AtomicLong(100);
    private final AtomicLong tickets = new AtomicLong(9000);

    public final RuleEngine.Settings settings = new RuleEngine.Settings() {
        @Override
        public int maxPerTick() {
            return maxPerTick;
        }

        @Override
        public int maxPerClientHour() {
            return maxPerClientHour;
        }

        @Override
        public Instant startupCutoff() {
            return startupCutoff;
        }
    };

    public RuleEngine engine() {
        Supplier<Instant> clock = () -> now;
        return new RuleEngine(this, this, this, this, this, settings, null, clock);
    }

    public Probe probe() {
        return (rule, link) -> probeAnswer;
    }

    // LinkStore
    @Override
    public Link findOpen(String key) {
        for (Link l : links) {
            if (l.isOpen() && l.getDedupeKey().equals(key)) {
                return l;
            }
        }
        return null;
    }

    @Override
    public Link insert(Link l) {
        l.setId(ids.incrementAndGet());
        links.add(l);
        return l;
    }

    @Override
    public void update(Link l) {
    }

    @Override
    public List<Link> openLinks() {
        List<Link> out = new ArrayList<>();
        for (Link l : links) {
            if (l.isOpen()) {
                out.add(l);
            }
        }
        return out;
    }

    @Override
    public int countCreatedSince(long clientId, Instant since) {
        int n = 0;
        for (Link l : links) {
            if (l.getHaloClientId() == clientId && !l.getFirstSeen().isBefore(since)) {
                n++;
            }
        }
        return n;
    }

    @Override
    public void recordSignal(Signal s, String key, Rule rule, Outcome o, String detail, Instant at) {
        outcomes.merge(o, 1, Integer::sum);
    }

    // Targets
    @Override
    public void enrich(Rule rule, Signal signal) {
    }

    @Override
    public Target resolve(Rule rule, Signal signal) {
        return target;
    }

    // Maintenance
    @Override
    public boolean active(Signal signal, Instant at) {
        return maintenance;
    }

    // TicketOps
    @Override
    public CreateResult create(Rule rule, Target t, Signal s, String key, String summary, String details, boolean customerVisible) {
        created.add(key + " | " + summary);
        return new CreateResult(createKind, createKind == CreateResult.Kind.CREATED ? Long.valueOf(tickets.incrementAndGet()) : null, "fake");
    }

    @Override
    public void addNote(Link link, String note, boolean visible) {
        notes.add(link.getDedupeKey() + " | " + note);
    }

    @Override
    public ResolveResult resolve(Link link, Rule rule, String reason) {
        resolved.add(link.getDedupeKey() + " | " + reason);
        return resolveResult;
    }

    // History
    @Override
    public void record(Link link, String event, String description) {
        history.add(event);
    }

    public int count(Outcome o) {
        return outcomes.getOrDefault(o, 0);
    }
}
