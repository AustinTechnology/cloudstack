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

import java.io.File;
import java.io.PrintWriter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;

import org.apache.cloudstack.halopsa.core.mapping.MappingResolver;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.CreateResult;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.ResolveResult;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Outcome;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;
import org.apache.cloudstack.halopsa.tickets.store.SeedRules;
import org.junit.Assume;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Dry-run of the real engine and the seed rules over a real {@code listAlerts} dump (skipped unless {@code -Dhalo.dryrun.input=<file> -Dhalo.dryrun.out=<file>}
 * are given; the input is made by {@code tools/prep_dryrun.py}). The dump is replayed oldest first with the clock set to each alert's own time and one engine
 * tick per minute, so dedupe, correlation and flood control behave as they would have done had the plugin been running. Nothing is sent anywhere: the ticket
 * operations only record what would be raised. Customer names, VM names, addresses and uuids are redacted in the report; clients appear as Halo ids.
 */
public class AlertDryRunReportTest {
    private static final DateTimeFormatter AWST = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Australia/Perth"));
    private static final ObjectMapper M = new ObjectMapper();

    /** World state: domain chain, VMs, hosts, site connections and the mapping, all from the live system. */
    static class World implements Ports.Targets {
        final Map<String, String> parent = new HashMap<>();
        final Map<String, Long> domainId = new HashMap<>();
        final Map<String, JsonNode> vmByKey = new HashMap<>();
        final Map<String, JsonNode> hostByKey = new HashMap<>();
        final Map<String, JsonNode> siteByName = new HashMap<>();
        final List<MappingRow> mapping = new ArrayList<>();
        final Map<Long, String> idDomain = new HashMap<>();
        long internalClient = 12;
        final Map<String, Integer> unmappedWhy = new TreeMap<>();
        final Map<String, String> redact = new LinkedHashMap<>();

        List<Long> chain(String domainUuid) {
            List<Long> out = new ArrayList<>();
            for (String d = domainUuid; d != null && domainId.containsKey(d); d = parent.get(d)) {
                out.add(domainId.get(d));
            }
            return out;
        }

        @Override
        public void enrich(Rule rule, Signal s) {
            String type = rule.getEntityType();
            if (type == null || rule.getEntityRegex() == null) {
                return;
            }
            Matcher m = rule.getEntityRegex().matcher((s.getSubject() == null ? "" : s.getSubject()) + "\n" + (s.getContent() == null ? "" : s.getContent()));
            if (!m.find()) {
                return;
            }
            String v = m.group(1).trim();
            if ("vm".equals(type) && vmByKey.containsKey(v)) {
                JsonNode vm = vmByKey.get(v);
                s.entity("vm", vm.get("uuid").asText(), vm.get("name").asText()).owner(domainId.get(vm.get("domain").asText()), vm.get("domain").asText(), 0L);
                redact.put(vm.get("name").asText(), "vm#" + Keys.sha1(vm.get("name").asText()).substring(0, 6));
            } else if ("host".equals(type) && hostByKey.containsKey(v)) {
                JsonNode h = hostByKey.get(v);
                s.entity("host", h.get("uuid").asText(), h.get("name").asText());
            } else if ("siteconnection".equals(type) && siteByName.containsKey(v)) {
                JsonNode c = siteByName.get(v);
                s.entity("siteconnection", c.get("uuid").asText(), c.get("name").asText());
                if (c.hasNonNull("domain")) {
                    s.owner(domainId.get(c.get("domain").asText()), c.get("domain").asText(), null);
                }
                redact.put(c.get("name").asText(), "site#" + Keys.sha1(c.get("name").asText()).substring(0, 6));
            }
        }

        @Override
        public Target resolve(Rule rule, Signal s) {
            switch (rule.getClientResolution()) {
                case INTERNAL:
                    return new Target(internalClient, null, false, null);
                case DOMAIN:
                    if (s.getDomainId() == null) {
                        return none("site connection or domain not found");
                    }
                    return viaMapping(new ResourceRef("Domain", s.getDomainUuid(), s.getDomainId(), 0), chain(s.getDomainUuid()));
                default:
                    if (s.getEntityUuid() == null || s.getDomainId() == null) {
                        return none("VM not found now (expunged, or not a user VM)");
                    }
                    return viaMapping(new ResourceRef("VirtualMachine", s.getEntityUuid(), s.getDomainId(), 0), chain(s.getDomainUuid()));
            }
        }

        private Target none(String why) {
            unmappedWhy.merge(why, 1, Integer::sum);
            return Target.none(why);
        }

        private Target viaMapping(ResourceRef ref, List<Long> chain) {
            Optional<MappingRow> r = MappingResolver.resolve(mapping, ref, chain, Instant.parse("2026-11-29T01:00:00Z"));
            return r.map(row -> new Target(row.getHaloClientId(), row.getHaloSiteId(), row.getServiceClass() == ServiceClass.CUSTOMER, null)).orElseGet(() -> none("VM or domain has no confirmed mapping row"));
        }
    }

    /** Records instead of writing. */
    static class Recorder implements Ports.LinkStore, Ports.Maintenance, Ports.TicketOps, Ports.History {
        final List<Link> links = new ArrayList<>();
        final Map<Outcome, Integer> outcomes = new TreeMap<>();
        final Map<String, Map<Outcome, Integer>> byRule = new TreeMap<>();
        final List<String> notes = new ArrayList<>();
        final Map<String, String> summaries = new HashMap<>();
        final Map<String, Rule> ruleByKey = new HashMap<>();
        final Map<String, Boolean> customerVisible = new HashMap<>();
        long ids = 0;
        int resolvedCount;

        @Override
        public Link findOpen(String key) {
            for (int i = links.size() - 1; i >= 0; i--) {
                if (links.get(i).isOpen() && links.get(i).getDedupeKey().equals(key)) {
                    return links.get(i);
                }
            }
            return null;
        }

        @Override
        public Link insert(Link l) {
            l.setId(++ids);
            links.add(l);
            return l;
        }

        @Override
        public void update(Link l) {
        }

        @Override
        public List<Link> openLinks() {
            List<Link> o = new ArrayList<>();
            for (Link l : links) {
                if (l.isOpen()) {
                    o.add(l);
                }
            }
            return o;
        }

        @Override
        public int countCreatedSince(long clientId, Instant since) {
            int n = 0;
            for (int i = links.size() - 1; i >= 0 && !links.get(i).getFirstSeen().isBefore(since.minusSeconds(0)); i--) {
                if (links.get(i).getHaloClientId() == clientId) {
                    n++;
                }
            }
            return n;
        }

        @Override
        public void recordSignal(Signal s, String key, Rule rule, Outcome o, String detail, Instant now) {
            outcomes.merge(o, 1, Integer::sum);
            byRule.computeIfAbsent(rule == null ? "(no rule)" : rule.getName(), k -> new TreeMap<>()).merge(o, 1, Integer::sum);
        }

        @Override
        public boolean active(Signal s, Instant now) {
            return false;
        }

        @Override
        public CreateResult create(Rule rule, Target t, Signal s, String key, String summary, String details, boolean visible) {
            summaries.put(key, summary);
            ruleByKey.put(key, rule);
            customerVisible.put(key, visible);
            return new CreateResult(CreateResult.Kind.DRY_RUN, null, "would create");
        }

        @Override
        public void addNote(Link l, String note, boolean v) {
            notes.add(l.getDedupeKey());
        }

        @Override
        public ResolveResult resolve(Link l, Rule rule, String reason) {
            resolvedCount++;
            return ResolveResult.DRY_RUN;
        }

        @Override
        public void record(Link l, String e, String d) {
        }
    }

    private static String redacted(World w, String text) {
        String t = text;
        for (Map.Entry<String, String> e : w.redact.entrySet()) {
            t = t.replace(e.getKey(), e.getValue());
        }
        t = t.replaceAll("(?i)(Site connection (?:down|issue|restored):\\s*).*", "$1<site>");
        return t.replaceAll("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f-]*", "<uuid>").replaceAll("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b", "<ip>").replaceAll("AVC\\d+", "<avc>");
    }

    private static Map<String, String> run(JsonNode in, World w, boolean enableRouter, StringBuilder detail, boolean full) {
        Recorder rec = new Recorder();
        List<Rule> rules = new ArrayList<>();
        long id = 1;
        for (Rule r : SeedRules.rules()) {
            r.setId(id).setUuid(String.format("%08d-0000", id++));
            if (enableRouter && r.getName().startsWith("Virtual router")) {
                r.setEnabled(true);
            }
            rules.add(r.compile());
        }
        rules.sort(Comparator.comparingInt(Rule::getPriorityOrder));
        Rule flood = null;
        for (Rule r : rules) {
            if (SeedRules.FLOOD_RULE.equals(r.getName())) {
                flood = r;
            }
        }
        final Instant[] now = {Instant.EPOCH};
        RuleEngine.Settings st = new RuleEngine.Settings() {
            @Override
            public int maxPerTick() {
                return 20;
            }

            @Override
            public int maxPerClientHour() {
                return 5;
            }

            @Override
            public Instant startupCutoff() {
                return Instant.EPOCH;
            }
        };
        RuleEngine e = new RuleEngine(rec, w, rec, rec, rec, st, null, () -> now[0]);
        List<JsonNode> alerts = new ArrayList<>();
        in.get("alerts").forEach(alerts::add);
        alerts.sort(Comparator.comparing((JsonNode a) -> a.get("sent").asText()).thenComparing(a -> a.get("id").asText()));
        long bucket = -1;
        Instant last = Instant.EPOCH;
        int n = 0;
        for (JsonNode a : alerts) {
            Instant at = java.time.OffsetDateTime.parse(a.get("sent").asText().replaceAll("\\+0000$", "+00:00")).toInstant();
            long b = at.getEpochSecond() / 60;
            if (b != bucket) {
                if (bucket >= 0) {
                    e.endTick(flood, new Target(12L, null, false, null));
                }
                now[0] = at;
                e.beginTick();
                bucket = b;
            }
            now[0] = at;
            last = at;
            Signal s = new Signal("alert", Integer.toString(++n), a.get("name").asText(), a.get("subject").asText(), a.get("subject").asText(), at);
            e.handle(rules, s);
        }
        e.endTick(flood, new Target(12L, null, false, null));
        // state-based recovery at the end of the window, from the live state of hosts and VMs
        Map<String, JsonNode> vmByUuid = new HashMap<>();
        w.vmByKey.values().forEach(v -> vmByUuid.put(v.get("uuid").asText(), v));
        Map<String, JsonNode> hostByUuid = new HashMap<>();
        w.hostByKey.values().forEach(h -> hostByUuid.put(h.get("uuid").asText(), h));
        now[0] = last;
        e.runProbes(rules, (rule, link) -> {
            if (link.getResourceUuid() == null) {
                return null;
            }
            if ("host_up".equals(rule.getProbe())) {
                JsonNode h = hostByUuid.get(link.getResourceUuid());
                return h == null ? null : "Up".equals(h.path("state").asText()) && "Enabled".equals(h.path("resourcestate").asText());
            }
            JsonNode v = vmByUuid.get(link.getResourceUuid());
            return v == null ? null : "Running".equals(v.path("state").asText());
        });
        Map<String, String> summary = new LinkedHashMap<>();
        summary.put("alerts evaluated", Integer.toString(alerts.size()));
        summary.put("window", AWST.format(Instant.parse(alerts.get(0).get("sent").asText().replace("+0000", "Z"))) + " to " + AWST.format(last) + " AWST");
        for (Map.Entry<Outcome, Integer> o : rec.outcomes.entrySet()) {
            summary.put("outcome " + o.getKey(), o.getValue().toString());
        }
        int open = 0;
        int resolved = 0;
        for (Link l : rec.links) {
            if (l.isOpen()) {
                open++;
            } else {
                resolved++;
            }
        }
        summary.put("would-raise tickets", Integer.toString(rec.links.size()));
        summary.put("  of which still open at the end", Integer.toString(open));
        summary.put("  of which resolved on a recovery signal or state", Integer.toString(resolved));
        summary.put("re-occurrence notes (rate limited)", Integer.toString(rec.notes.size()));
        if (full && detail != null) {
            detail.append("\n## Why signals were `unmapped` (no ticket, per P22)\n\n");
            for (Map.Entry<String, Integer> u : w.unmappedWhy.entrySet()) {
                detail.append("- ").append(u.getKey()).append(": ").append(u.getValue()).append('\n');
            }
            detail.append("\n## Outcomes by rule\n\n| Rule | Outcomes |\n|---|---|\n");
            for (Map.Entry<String, Map<Outcome, Integer>> r : rec.byRule.entrySet()) {
                detail.append("| ").append(r.getKey()).append(" | ").append(r.getValue()).append(" |\n");
            }
            detail.append("\n## Would-raise tickets (oldest first)\n\n| # | First seen (AWST) | Rule | Halo client (class) | Priority | Signals | End state | Summary (redacted) |\n|---|---|---|---|---|---|---|---|\n");
            int i = 0;
            Map<Long, String> classOf = new HashMap<>();
            for (MappingRow r : w.mapping) {
                classOf.put(r.getHaloClientId(), r.getServiceClass().db());
            }
            for (Link l : rec.links) {
                Rule r = rec.ruleByKey.get(l.getDedupeKey());
                detail.append("| ").append(++i).append(" | ").append(AWST.format(l.getFirstSeen())).append(" | ").append(r.getName()).append(" | ").append(l.getHaloClientId()).append(" (")
                        .append(l.getHaloClientId() == w.internalClient ? "internal" : classOf.getOrDefault(l.getHaloClientId(), "?")).append(") | P").append(r.getPriorityId()).append(" | ")
                        .append(l.getOccurrenceCount()).append(" | ").append(l.getState()).append(l.getResolved() != null && l.isOpen() ? " (recovery noted)" : "").append(" | ")
                        .append(redacted(w, rec.summaries.get(l.getDedupeKey())).replace("|", "/")).append(" |\n");
            }
        }
        return summary;
    }

    @Test
    public void replayTheRealAlertsAndReportWhatWouldBeRaised() throws Exception {
        String input = System.getProperty("halo.dryrun.input");
        String out = System.getProperty("halo.dryrun.out");
        Assume.assumeNotNull(input, out);
        JsonNode in = M.readTree(new File(input));
        World w = new World();
        long next = 1;
        for (JsonNode d : in.get("domains")) {
            w.domainId.put(d.get("uuid").asText(), next);
            w.idDomain.put(next, d.get("uuid").asText());
            next++;
            if (d.hasNonNull("parent")) {
                w.parent.put(d.get("uuid").asText(), d.get("parent").asText());
            }
        }
        for (JsonNode v : in.get("vms")) {
            w.vmByKey.put(v.get("uuid").asText(), v);
            w.vmByKey.putIfAbsent(v.get("name").asText(), v);
            if (v.hasNonNull("instancename")) {
                w.vmByKey.putIfAbsent(v.get("instancename").asText(), v);
            }
        }
        for (JsonNode h : in.get("hosts")) {
            w.hostByKey.put(h.get("uuid").asText(), h);
            w.hostByKey.putIfAbsent(h.get("name").asText(), h);
        }
        for (JsonNode c : in.get("sites")) {
            w.siteByName.put(c.get("name").asText(), c);
        }
        long mid = 1;
        for (JsonNode m : in.get("mapping")) {
            MappingRow r = new MappingRow().setId(mid++).setHaloClientId(m.get("client").asLong()).setServiceClass(ServiceClass.fromDb(m.get("class").asText())).setBillable(m.get("billable").asBoolean())
                    .setValidFrom(Instant.parse("2026-11-29T00:00:00Z"));
            if ("domain".equals(m.get("scope").asText())) {
                r.setScope(MappingRow.Scope.DOMAIN).setDomainId(w.domainId.get(m.get("domain_uuid").asText()));
            } else {
                r.setScope(MappingRow.Scope.RESOURCE).setResourceType("VirtualMachine").setResourceUuid(m.get("vm_uuid").asText());
            }
            w.mapping.add(r);
        }
        StringBuilder doc = new StringBuilder("# Alert to ticket dry-run (tickets lane, redacted)\n\n");
        doc.append("Engine and seed rules as built, replayed over the CloudStack alerts listed by the production API (read-only). Nothing was sent to Halo. ")
                .append("Resolution used the draft customer mapping (confirmed rows only) and the live VM, host and site-connection lists. ")
                .append("The clock is set to each alert's own time and the engine ticks once a minute, with the default flood limits (20 per tick, 5 per client per hour).\n\n")
                .append("**Reading it.** State-based recovery (host Up, VM Running) is polled on every live tick and cannot be replayed from history, so it runs once at the end of the window against current state; ")
                .append("host and VM tickets shown as `open` or `expired` here would mostly have been auto-resolved when the host came back. Alert-to-alert recoveries (site connection restored, proxy and secondary storage VM up) are replayed in full. ")
                .append("The client is the Halo client id from the draft mapping; names are never printed.\n\n## Summary: seed rules as shipped\n\n");
        StringBuilder detail = new StringBuilder();
        Map<String, String> base = run(in, w, false, detail, true);
        for (Map.Entry<String, String> e : base.entrySet()) {
            doc.append("- ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        w.unmappedWhy.clear();
        Map<String, String> router = run(in, w, true, null, false);
        doc.append("\n## What enabling the (disabled) router-health rule would add\n\n");
        for (Map.Entry<String, String> e : router.entrySet()) {
            if (!e.getValue().equals(base.get(e.getKey()))) {
                doc.append("- ").append(e.getKey()).append(": ").append(base.getOrDefault(e.getKey(), "0")).append(" -> ").append(e.getValue()).append('\n');
            }
        }
        doc.append(detail);
        try (PrintWriter pw = new PrintWriter(out, "UTF-8")) {
            pw.print(doc);
        }
    }
}
