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
package org.apache.cloudstack.halopsa.tickets.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * One row of {@code halo_alert_rule}: what a signal must look like, which Halo client it goes to, the ticket shape and how it recovers.
 * {@code match_json} keys: {@code names}, {@code name_prefixes}, {@code subject_regex}, {@code exclude_regex}, {@code key_regex}, {@code key_strip},
 * {@code entity_regex}, {@code entity_type} (vm, host, siteconnection), {@code event_types} (regex), {@code levels}. {@code recovery_json} keys:
 * {@code subject_regex} (a recovery signal of this rule) and {@code probe} ({@code host_up}, {@code vm_running}: state read on every tick).
 */
public class Rule {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public enum Resolution { RESOURCE, DOMAIN, INTERNAL }

    private long id;
    private String uuid;
    private String name;
    private int priorityOrder = 100;
    private String source = "alert";
    private String matchJson;
    private Resolution clientResolution = Resolution.INTERNAL;
    private int ticketTypeId = 27;
    private Integer slaId;
    private Integer priorityId;
    private String team;
    private boolean customerVisible;
    private String recoveryJson;
    private boolean autoResolve = true;
    private int resolveStatusId = 9;
    private int correlateWindowSeconds = 86400;
    private int reoccurNoteIntervalSeconds = 3600;
    private boolean enabled = true;
    private String note;

    private List<String> names = new ArrayList<>();
    private List<String> namePrefixes = new ArrayList<>();
    private Pattern subjectRegex;
    private Pattern excludeRegex;
    private Pattern keyRegex;
    private Pattern keyStrip;
    private Pattern entityRegex;
    private String entityType;
    private Pattern eventTypes;
    private List<String> levels = new ArrayList<>();
    private Pattern recoverySubject;
    private String probe;

    /** Parses {@code matchJson} and {@code recoveryJson}; throws {@link IllegalArgumentException} for a bad document or regex, so a rule is rejected when it is saved. */
    public Rule compile() {
        JsonNode m = parse(matchJson, "match_json");
        names = list(m.get("names"));
        namePrefixes = list(m.get("name_prefixes"));
        subjectRegex = regex(m, "subject_regex");
        excludeRegex = regex(m, "exclude_regex");
        keyRegex = regex(m, "key_regex");
        keyStrip = regex(m, "key_strip");
        entityRegex = regex(m, "entity_regex");
        entityType = m.hasNonNull("entity_type") ? m.get("entity_type").asText() : null;
        eventTypes = regex(m, "event_types");
        levels = list(m.get("levels"));
        JsonNode r = parse(recoveryJson, "recovery_json");
        recoverySubject = regex(r, "subject_regex");
        probe = r.hasNonNull("probe") ? r.get("probe").asText() : null;
        if (probe != null && !probe.equals("host_up") && !probe.equals("vm_running")) {
            throw new IllegalArgumentException("recovery_json probe must be host_up or vm_running");
        }
        return this;
    }

    private static JsonNode parse(String json, String what) {
        if (json == null || json.trim().isEmpty()) {
            return MAPPER.createObjectNode();
        }
        try {
            JsonNode n = MAPPER.readTree(json);
            if (!n.isObject()) {
                throw new IllegalArgumentException(what + " must be a JSON object");
            }
            return n;
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException(what + " is not valid JSON: " + e.getMessage());
        }
    }

    private static List<String> list(JsonNode n) {
        List<String> out = new ArrayList<>();
        if (n != null && n.isArray()) {
            for (JsonNode e : n) {
                out.add(e.asText());
            }
        }
        return out;
    }

    private static Pattern regex(JsonNode n, String key) {
        if (n == null || !n.hasNonNull(key)) {
            return null;
        }
        try {
            return Pattern.compile(n.get(key).asText());
        } catch (java.util.regex.PatternSyntaxException e) {
            throw new IllegalArgumentException(key + " is not a valid regular expression: " + e.getDescription());
        }
    }

    public boolean isRecoverySignal(Signal s) {
        return recoverySubject != null && s.getSubject() != null && recoverySubject.matcher(s.getSubject()).find();
    }

    public boolean hasProbe() {
        return probe != null;
    }

    public String getProbe() {
        return probe;
    }

    /** Does the signal belong to this rule: source, name or event type, level, then the subject filters. Recovery signals pass the subject filter by their own regex. */
    public boolean matches(Signal s) {
        if (!enabled || !source.equals(s.getSource())) {
            return false;
        }
        if ("event".equals(source)) {
            if (eventTypes == null || s.getName() == null || !eventTypes.matcher(s.getName()).find()) {
                return false;
            }
            if (!levels.isEmpty() && !levels.contains(s.getLevel())) {
                return false;
            }
        } else if (!names.isEmpty() || !namePrefixes.isEmpty()) {
            boolean ok = names.contains(s.getName());
            for (String p : namePrefixes) {
                ok |= s.getName() != null && s.getName().startsWith(p);
            }
            if (!ok) {
                return false;
            }
        } else {
            return false;
        }
        String subject = s.getSubject() == null ? "" : s.getSubject();
        if (isRecoverySignal(s)) {
            return true;
        }
        if (excludeRegex != null && excludeRegex.matcher(subject).find()) {
            return false;
        }
        return subjectRegex == null || subjectRegex.matcher(subject).find();
    }

    public String subjectForKey(String subject) {
        String t = subject == null ? "" : subject;
        return keyStrip == null ? t : keyStrip.matcher(t).replaceFirst("");
    }

    public Pattern getKeyRegex() {
        return keyRegex;
    }

    public Pattern getEntityRegex() {
        return entityRegex;
    }

    public String getEntityType() {
        return entityType;
    }

    public long getId() {
        return id;
    }

    public Rule setId(long id) {
        this.id = id;
        return this;
    }

    public String getUuid() {
        return uuid;
    }

    public Rule setUuid(String uuid) {
        this.uuid = uuid;
        return this;
    }

    public String getName() {
        return name;
    }

    public Rule setName(String name) {
        this.name = name;
        return this;
    }

    public int getPriorityOrder() {
        return priorityOrder;
    }

    public Rule setPriorityOrder(int priorityOrder) {
        this.priorityOrder = priorityOrder;
        return this;
    }

    public String getSource() {
        return source;
    }

    public Rule setSource(String source) {
        this.source = source;
        return this;
    }

    public String getMatchJson() {
        return matchJson;
    }

    public Rule setMatchJson(String matchJson) {
        this.matchJson = matchJson;
        return this;
    }

    public Resolution getClientResolution() {
        return clientResolution;
    }

    public Rule setClientResolution(Resolution clientResolution) {
        this.clientResolution = clientResolution;
        return this;
    }

    public int getTicketTypeId() {
        return ticketTypeId;
    }

    public Rule setTicketTypeId(int ticketTypeId) {
        this.ticketTypeId = ticketTypeId;
        return this;
    }

    public Integer getSlaId() {
        return slaId;
    }

    public Rule setSlaId(Integer slaId) {
        this.slaId = slaId;
        return this;
    }

    public Integer getPriorityId() {
        return priorityId;
    }

    public Rule setPriorityId(Integer priorityId) {
        this.priorityId = priorityId;
        return this;
    }

    public String getTeam() {
        return team;
    }

    public Rule setTeam(String team) {
        this.team = team;
        return this;
    }

    public boolean isCustomerVisible() {
        return customerVisible;
    }

    public Rule setCustomerVisible(boolean customerVisible) {
        this.customerVisible = customerVisible;
        return this;
    }

    public String getRecoveryJson() {
        return recoveryJson;
    }

    public Rule setRecoveryJson(String recoveryJson) {
        this.recoveryJson = recoveryJson;
        return this;
    }

    public boolean isAutoResolve() {
        return autoResolve;
    }

    public Rule setAutoResolve(boolean autoResolve) {
        this.autoResolve = autoResolve;
        return this;
    }

    public int getResolveStatusId() {
        return resolveStatusId;
    }

    public Rule setResolveStatusId(int resolveStatusId) {
        this.resolveStatusId = resolveStatusId;
        return this;
    }

    public int getCorrelateWindowSeconds() {
        return correlateWindowSeconds;
    }

    public Rule setCorrelateWindowSeconds(int correlateWindowSeconds) {
        this.correlateWindowSeconds = correlateWindowSeconds;
        return this;
    }

    public int getReoccurNoteIntervalSeconds() {
        return reoccurNoteIntervalSeconds;
    }

    public Rule setReoccurNoteIntervalSeconds(int reoccurNoteIntervalSeconds) {
        this.reoccurNoteIntervalSeconds = reoccurNoteIntervalSeconds;
        return this;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Rule setEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    public String getNote() {
        return note;
    }

    public Rule setNote(String note) {
        this.note = note;
        return this;
    }

    public List<String> getNames() {
        return Collections.unmodifiableList(names);
    }
}
