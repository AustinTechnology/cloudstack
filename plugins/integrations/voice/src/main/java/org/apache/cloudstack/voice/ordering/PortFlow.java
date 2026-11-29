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
package org.apache.cloudstack.voice.ordering;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.apache.cloudstack.voice.carrier.CarrierPort;
import org.apache.cloudstack.voice.carrier.CarrierPorting;
import org.apache.cloudstack.voice.carrier.otw.OtwPorting;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.VoiceNumberService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The read-only port mirror (D17) and the one thing done on completion: the numbers of a port an admin linked to a domain are assigned to it
 * and routed as the admin chose. Nothing is ever written to OTW. A port that cannot be finished (the number is not on the account yet, a route
 * fails) is retried on every sync; the failure is reported once.
 */
public class PortFlow {
    private static final Logger LOG = LogManager.getLogger(PortFlow.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Details pages read per sync run: the first run sees every port, and the portal's request budget is shared. */
    static final int DETAILS_PER_RUN = 3;
    static final Duration TIMELINE_FRESH = Duration.ofMinutes(5);
    public static final String[] LISTS = {"active", "inactive", "completed"};

    private final PortRow.Repo repo;
    private final HistoryService history;
    private final AssignmentService assignments;
    private final VoiceNumberService numberService;
    private final VoiceAlerts alerts;
    private final Clock clock;
    private final Set<Long> reported = new HashSet<>();

    public PortFlow(PortRow.Repo repo, HistoryService history, AssignmentService assignments, VoiceNumberService numberService, VoiceAlerts alerts, Clock clock) {
        this.repo = repo;
        this.history = history;
        this.assignments = assignments;
        this.numberService = numberService;
        this.alerts = alerts;
        this.clock = clock;
    }

    /** One sync pass. {@code full} also reads the inactive and completed lists (once a day); a failed list read leaves everything as it was. */
    public void sync(long providerId, CarrierPorting porting, boolean full) {
        Instant now = clock.instant();
        List<PortRow> changed = new ArrayList<>();
        for (String state : LISTS) {
            if (!full && !"active".equals(state)) {
                continue;
            }
            for (CarrierPort cp : porting.list(state)) {
                PortRow row = repo.find(providerId, cp.carrierPortId);
                if (row == null) {
                    row = new PortRow();
                    row.uuid = UUID.randomUUID().toString();
                    row.providerId = providerId;
                    row.carrierPortId = cp.carrierPortId;
                    copy(cp, row, state);
                    row.statusChanged = now;
                    repo.insert(row);
                    history.record("port", row.uuid, "VOICE.PORT.SEEN", "Port " + row.carrierPortId + " seen: " + row.status, null);
                    continue;
                }
                String old = row.status;
                copy(cp, row, state);
                boolean moved = !Objects.equals(old, row.status);
                if (moved) {
                    row.statusChanged = now;
                    history.record("port", row.uuid, "VOICE.PORT.STATUS", "Status: " + old + " to " + row.status, null);
                    changed.add(row);
                }
                repo.saveSeen(row);
                if (moved && row.completed() && row.domainId == null) {
                    alerts.raise("Number port " + row.carrierPortId + " completed", "Port " + row.carrierPortId + " completed at OTW and is not linked to a domain: its numbers need assigning and routing.");
                }
            }
        }
        readDetails(providerId, porting, changed);
        for (PortRow row : repo.pendingCompletion(providerId)) {
            applyCompletion(row);
        }
    }

    private static void copy(CarrierPort cp, PortRow row, String listState) {
        row.listState = listState;
        row.description = cp.description;
        row.portType = cp.portType;
        row.status = cp.status;
        row.carrierUpdated = cp.lastUpdated;
        row.portDate = cp.portDate;
        if (cp instanceof OtwPorting.Port) {
            row.followupDate = ((OtwPorting.Port) cp).followupDate;
            row.losingCarrier = ((OtwPorting.Port) cp).losingCarrier;
        }
    }

    private void readDetails(long providerId, CarrierPorting porting, List<PortRow> changed) {
        List<PortRow> todo = new ArrayList<>();
        for (PortRow r : changed) {
            if (todo.size() < DETAILS_PER_RUN) {
                todo.add(r);
            }
        }
        for (PortRow r : repo.withoutNumbers(providerId, DETAILS_PER_RUN)) {
            if (todo.size() < DETAILS_PER_RUN && todo.stream().noneMatch(t -> t.id == r.id)) {
                todo.add(r);
            }
        }
        for (PortRow r : todo) {
            try {
                refreshTimeline(r, porting);
            } catch (RuntimeException e) {
                LOG.debug("Port {} details not read: {}", r.carrierPortId, e.getMessage());
                return;
            }
        }
    }

    /** Reads the details page now and stores the numbers and the status history. */
    public PortRow refreshTimeline(PortRow row, CarrierPorting porting) {
        CarrierPort d = porting.get(row.carrierPortId);
        if (d.numbers != null) {
            row.numbers = d.numbers;
        }
        if (d instanceof OtwPorting.Port) {
            row.timelineJson = timelineJson(((OtwPorting.Port) d).history);
        }
        row.timelineRead = clock.instant();
        repo.saveTimeline(row);
        return row;
    }

    /** True when the stored timeline is older than five minutes (a detail view then reads live, as for numbers). */
    public boolean stale(PortRow row) {
        return row.timelineRead == null || row.timelineRead.isBefore(clock.instant().minus(TIMELINE_FRESH));
    }

    static String timelineJson(List<String[]> history) {
        ArrayNode a = MAPPER.createArrayNode();
        for (String[] h : history) {
            ObjectNode o = a.addObject();
            o.put("when", h[0]);
            o.put("status", h[1]);
            o.put("note", h[2]);
        }
        return a.toString();
    }

    /** Assigns a completed, linked port's numbers to its domain and routes them. Marked applied only when every step worked. */
    void applyCompletion(PortRow row) {
        List<String> keys = NumberKeys.keys(row.numbers);
        if (keys.isEmpty() || row.domainId == null) {
            return;
        }
        Instant now = clock.instant();
        try {
            List<Destination> routing = OrderFlow.parseRouting(row.completionRoutingJson);
            for (String key : keys) {
                Long owner = assignments.resolve(SubjectType.DID, key, now);
                if (owner == null) {
                    assignments.assign(SubjectType.DID, row.providerId, key, row.domainId, false, now, null);
                } else if (owner != row.domainId.longValue()) {
                    throw new IllegalStateException(key + " is already assigned to another customer");
                }
            }
            if (numberService != null) {
                for (String key : keys) {
                    if (!routing.isEmpty()) {
                        numberService.route(key, routing, null);
                    }
                }
            } else if (!routing.isEmpty()) {
                throw new IllegalStateException("the numbers area is not installed, so the routing cannot be applied");
            }
        } catch (RuntimeException e) {
            if (reported.add(row.id)) {
                history.record("port", row.uuid, "VOICE.PORT.COMPLETE", "Completion not finished yet (retried every sync): " + e.getMessage(), null);
                alerts.raise("Number port " + row.carrierPortId + " completion needs attention", "Port " + row.carrierPortId + " completed but its numbers could not be assigned or routed: " + e.getMessage());
            }
            return;
        }
        row.completionApplied = now;
        repo.markApplied(row);
        reported.remove(row.id);
        history.record("port", row.uuid, "VOICE.PORT.COMPLETE", "Numbers " + row.numbers + " assigned to the domain" + (row.completionRoutingJson == null ? "" : " and routed"), null);
        alerts.raise("Number port " + row.carrierPortId + " completed", "Port " + row.carrierPortId + " completed; numbers " + row.numbers + " are assigned"
                + (row.completionRoutingJson == null ? "." : " and routed as chosen."));
    }

    /** The parsed timeline as plain rows, newest first. */
    public static List<Map<String, String>> timeline(String json, boolean withNotes) {
        List<Map<String, String>> out = new ArrayList<>();
        if (json == null) {
            return out;
        }
        try {
            for (com.fasterxml.jackson.databind.JsonNode n : MAPPER.readTree(json)) {
                Map<String, String> m = new LinkedHashMap<>();
                m.put("when", n.path("when").asText());
                m.put("status", n.path("status").asText());
                if (withNotes) {
                    m.put("note", n.path("note").asText());
                }
                out.add(m);
            }
        } catch (java.io.IOException e) {
            return out;
        }
        return out;
    }
}
