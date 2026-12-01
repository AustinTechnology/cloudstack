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
package org.apache.cloudstack.voice.pbx;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.SyncContext;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.yeastar.YeastarReads;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The Yeastar read poll (DESIGN 3.4): every run (5 minutes) {@code extension/list}; every 15 minutes {@code trunk/list}; hourly
 * {@code system/information} and {@code system/capacity}, all on the PBX's one held token. Phones are polled by the phones lane. Health:
 * {@code ok} when the API answers and no trunk is in status 41, 42 or 43, {@code degraded} when one is or more than half of the PBX's active
 * phones are unregistered, {@code down} after three consecutive API failures. A transition writes a History row and an alert 122.
 */
public class PbxPoller {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final Duration TRUNK_EVERY = Duration.ofMinutes(15);
    static final Duration SYSTEM_EVERY = Duration.ofHours(1);
    static final int DOWN_AFTER = 3;

    private final PbxRepo repo;
    private final PseGateway pse;
    private final HistoryService history;
    private final VoiceAlerts alerts;
    private final Supplier<Instant> clock;

    public PbxPoller(PbxRepo repo, PseGateway pse, HistoryService history, VoiceAlerts alerts, Supplier<Instant> clock) {
        this.repo = repo;
        this.pse = pse;
        this.history = history;
        this.alerts = alerts;
        this.clock = clock;
    }

    /** The PBXs worth polling: Yeastar PSEs with API credentials that are not in setup. */
    public List<Long> targets() {
        List<Long> out = new ArrayList<>();
        for (PbxRow r : repo.all()) {
            if ("yeastar_pse".equals(r.kind) && r.hasApiCredentials && r.baseUrl != null && !r.inSetup()) {
                out.add(r.id);
            }
        }
        return out;
    }

    /** The scheduled task for one PBX. */
    public void run(SyncContext ctx) {
        pollOne(ctx.target(), ctx);
    }

    void pollOne(long pbxId, SyncContext ctx) {
        PbxRow pbx = repo.findById(pbxId);
        if (pbx == null || !pbx.hasApiCredentials || pbx.inSetup()) {
            return;
        }
        Instant now = clock.get();
        ObjectNode cursor = parse(ctx == null ? null : ctx.cursor());
        int failures = cursor.path("fail").asInt(0);
        boolean trunkBad = cursor.path("trunkBad").asBoolean(false);
        try {
            PseApi api = pse.api(pbxId);
            List<YeastarReads.Extension> exts = api.extensions();
            List<PbxRepo.ExtRow> rows = new ArrayList<>();
            for (YeastarReads.Extension e : exts) {
                rows.add(new PbxRepo.ExtRow(e.id, e.number, e.name, e.sipPhoneOnline, now));
            }
            repo.replaceExtensions(pbxId, rows, now);
            if (due(cursor, "trunkAt", now, TRUNK_EVERY)) {
                trunkBad = false;
                for (YeastarReads.Trunk t : api.trunks()) {
                    trunkBad |= t.status == 41 || t.status == 42 || t.status == 43;
                }
                cursor.put("trunkAt", now.getEpochSecond());
            }
            if (due(cursor, "sysAt", now, SYSTEM_EVERY)) {
                YeastarReads.SystemInfo info = api.systemInformation();
                YeastarReads.Capacity cap = api.systemCapacity();
                ObjectNode capJson = MAPPER.createObjectNode();
                capJson.put("extensions", cap.extensionCapacity);
                capJson.put("extensions_used", cap.extensionUsed);
                capJson.put("concurrent", cap.concurrentCapacity);
                repo.setVersion(pbx.uuid, info.firmware, capJson.toString());
                cursor.put("sysAt", now.getEpochSecond());
            }
            failures = 0;
        } catch (CloudRuntimeException e) {
            failures++;
        }
        cursor.put("fail", failures);
        cursor.put("trunkBad", trunkBad);
        int[] phones = repo.phoneCounts(pbxId);
        final String before = StringUtils.defaultIfBlank(pbx.health, "unknown");
        String health = health(before, failures, trunkBad, phones[0], phones[1]);
        if (failures == 0) {
            repo.setHealth(pbx.uuid, health, now);
        } else if (!health.equals(before)) {
            repo.setHealth(pbx.uuid, health, null);
        }
        transition(pbx, before, health, failures, trunkBad, phones);
        if (ctx != null) {
            ctx.setCursor(cursor.toString());
        }
    }

    /** Pure health rule (DESIGN 3.4). Below three failures the previous health stands. */
    static String health(String previous, int failures, boolean trunkBad, int phonesTotal, int phonesDown) {
        if (failures >= DOWN_AFTER) {
            return "down";
        }
        if (failures > 0) {
            return StringUtils.defaultIfBlank(previous, "unknown");
        }
        if (trunkBad || phonesTotal > 0 && phonesDown * 2 > phonesTotal) {
            return "degraded";
        }
        return "ok";
    }

    private void transition(PbxRow pbx, String before, String health, int failures, boolean trunkBad, int[] phones) {
        if (before.equals(health)) {
            return;
        }
        String why = "down".equals(health) ? failures + " API calls in a row failed" : trunkBad ? "a trunk is not registered or unreachable"
                : "degraded".equals(health) ? phones[1] + " of " + phones[0] + " phones are unregistered" : "the PBX answers and its trunks are healthy";
        history.record("pbx", pbx.uuid, "VOICE.PBX.HEALTH", "Health " + before + " to " + health + ": " + why, null);
        // the first evaluation after a restart never alerts (VoiceAlerts); unknown to ok is a first reading, not news
        alerts.raiseOnTransition("pbx.health." + pbx.id, "ok".equals(health) ? VoiceAlerts.State.OK : VoiceAlerts.State.FAULT, "Voice: PBX " + pbx.name + " is " + health, why);
    }

    private static boolean due(ObjectNode cursor, String field, Instant now, Duration every) {
        long last = cursor.path(field).asLong(0);
        return last == 0 || now.getEpochSecond() - last >= every.getSeconds();
    }

    private static ObjectNode parse(String json) {
        if (StringUtils.isBlank(json)) {
            return MAPPER.createObjectNode();
        }
        try {
            JsonNode n = MAPPER.readTree(json);
            return n instanceof ObjectNode ? (ObjectNode) n : MAPPER.createObjectNode();
        } catch (IOException e) {
            return MAPPER.createObjectNode();
        }
    }
}
