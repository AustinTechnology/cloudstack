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
package org.apache.cloudstack.halopsa.core.outbox;

import java.time.Instant;
import java.util.UUID;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.client.HaloRestClient;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloAmbiguousException;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriteIntent;
import org.apache.cloudstack.halopsa.spi.HaloWriteResult;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.apache.cloudstack.halopsa.spi.Reconciler;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The single Halo write path (DESIGN P15). Mode {@code off}: refused. {@code dryrun}: reconcile read, store the row, send nothing.
 * {@code live}: reconcile read, send, readback. A POST is never retried after an ambiguous failure: the row becomes {@code unknown}.
 */
public class OutboxWriter implements HaloWriter {
    private static final Logger LOG = LogManager.getLogger(OutboxWriter.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final FeatureModes modes;
    private final HaloRestClient client;
    private final java.util.function.Supplier<Long> providerId;
    private final HistoryService history;
    private final HaloMetrics metrics;

    public OutboxWriter(FeatureModes modes, HaloRestClient client, java.util.function.Supplier<Long> providerId, HistoryService history, HaloMetrics metrics) {
        this.modes = modes;
        this.client = client;
        this.providerId = providerId;
        this.history = history;
        this.metrics = metrics;
    }

    @Override
    public HaloWriteResult submit(HaloWriteIntent intent) {
        Mode mode = modes.modeFor(intent.getFeature());
        if (mode == Mode.OFF) {
            return new HaloWriteResult(0, null, OutboxState.rejected, null, "HaloPSA " + intent.getFeature().id() + " is off");
        }
        HaloDb.update("UPDATE cloud.halo_outbox SET state = 'superseded' WHERE natural_key = ? AND state = 'planned'", intent.getNaturalKey());
        String uuid = UUID.randomUUID().toString();
        Reconciler.Before before = null;
        String readError = null;
        if (intent.getReconciler() != null) {
            try {
                before = intent.getReconciler().before(client);
            } catch (HaloApiException e) {
                readError = "Reconcile read failed: " + e.getMessage();
            }
        }
        if (mode == Mode.DRYRUN) {
            String summary = readError != null ? readError : before != null ? before.getSummary() : "would " + intent.getMethod() + " " + intent.getPath();
            long id = insert(uuid, intent, Mode.DRYRUN, OutboxState.dry_run, summary, readError, before == null ? null : before.getExistingId());
            finish(intent, id, uuid, OutboxState.dry_run, summary);
            return new HaloWriteResult(id, uuid, OutboxState.dry_run, before == null ? null : before.getExistingId(), summary);
        }
        // live
        if (readError != null) {
            long id = insert(uuid, intent, Mode.LIVE, OutboxState.planned, null, readError, null);
            finish(intent, id, uuid, OutboxState.planned, readError);
            return new HaloWriteResult(id, uuid, OutboxState.planned, null, readError);
        }
        if (before != null && before.getAction() == Reconciler.Before.Action.NO_CHANGE) {
            long id = insert(uuid, intent, Mode.LIVE, OutboxState.no_change, before.getSummary(), null, before.getExistingId());
            supersedeOpen(intent.getNaturalKey(), id);
            finish(intent, id, uuid, OutboxState.no_change, before.getSummary());
            return new HaloWriteResult(id, uuid, OutboxState.no_change, before.getExistingId(), before.getSummary());
        }
        String payload = intent.getPayloadJson();
        Long existing = before == null ? null : before.getExistingId();
        if (existing != null && "POST".equals(intent.getMethod())) {
            payload = withId(payload, existing);
        }
        long id = insert(uuid, intent, Mode.LIVE, OutboxState.planned, before == null ? null : before.getSummary(), null, existing);
        return send(id, uuid, intent, payload);
    }

    private HaloWriteResult send(long id, String uuid, HaloWriteIntent intent, String payload) {
        HaloDb.update("UPDATE cloud.halo_outbox SET attempts = attempts + 1, sent = ? WHERE id = ?", Instant.now(), id);
        JsonNode response;
        try {
            response = client.send(intent.getMethod(), intent.getPath(), payload, CallClass.WRITE);
        } catch (HaloAmbiguousException e) {
            setState(id, OutboxState.unknown, e.getStatus(), null, e.getMessage(), null);
            finish(intent, id, uuid, OutboxState.unknown, e.getMessage());
            return new HaloWriteResult(id, uuid, OutboxState.unknown, null, e.getMessage());
        } catch (HaloApiException | IllegalStateException e) {
            int status = e instanceof HaloApiException ? ((HaloApiException) e).getStatus() : 0;
            setState(id, OutboxState.rejected, status, null, e.getMessage(), null);
            finish(intent, id, uuid, OutboxState.rejected, e.getMessage());
            return new HaloWriteResult(id, uuid, OutboxState.rejected, null, e.getMessage());
        }
        JsonNode first = response != null && response.isArray() && response.size() > 0 ? response.get(0) : response;
        Long objectId = first != null && first.hasNonNull("id") ? first.get("id").asLong() : null;
        setState(id, OutboxState.sent, 200, StringUtils.abbreviate(response == null ? "" : response.toString(), 2000), null, objectId);
        OutboxState end = OutboxState.sent;
        String detail = "sent";
        if (intent.getReconciler() != null) {
            try {
                Reconciler.After after = intent.getReconciler().after(client, first);
                if (after.isOk()) {
                    end = OutboxState.verified;
                    detail = "verified";
                    if (after.getObjectId() != null) {
                        objectId = after.getObjectId();
                    }
                } else {
                    end = OutboxState.rejected;
                    detail = "Readback mismatch: " + after.getDetail();
                }
            } catch (HaloApiException e) {
                end = OutboxState.unknown;
                detail = "Sent, but the readback failed: " + e.getMessage();
            }
        } else {
            end = OutboxState.verified;
            detail = "sent (no readback requested)";
        }
        if (end == OutboxState.verified) {
            HaloDb.update("UPDATE cloud.halo_outbox SET state = 'verified', verified = ?, halo_object_id = COALESCE(?, halo_object_id), error = NULL WHERE id = ?", Instant.now(), objectId, id);
            supersedeOpen(intent.getNaturalKey(), id);
        } else {
            setState(id, end, 200, null, detail, objectId);
        }
        finish(intent, id, uuid, end, detail);
        return new HaloWriteResult(id, uuid, end, objectId, detail);
    }

    private long insert(String uuid, HaloWriteIntent i, Mode mode, OutboxState state, String summary, String error, Long haloObjectId) {
        return HaloDb.insert("INSERT INTO cloud.halo_outbox (uuid, provider_id, feature, operation, natural_key, method, path, payload_json, mode, state, response_summary, "
                + "halo_object_type, halo_object_id, error, created_by, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                uuid, providerId.get(), i.getFeature().id(), i.getOperation(), i.getNaturalKey(), i.getMethod(), i.getPath(), i.getPayloadJson(),
                mode.name().toLowerCase(), state.name(), StringUtils.abbreviate(summary, 2000), i.getHaloObjectType(),
                haloObjectId != null ? haloObjectId : i.getHaloObjectId(), StringUtils.abbreviate(error, 2000), i.getUserId(), Instant.now());
    }

    private static void setState(long id, OutboxState s, int status, String summary, String error, Long objectId) {
        HaloDb.update("UPDATE cloud.halo_outbox SET state = ?, http_status = ?, response_summary = COALESCE(?, response_summary), error = ?, halo_object_id = COALESCE(?, halo_object_id) WHERE id = ?",
                s.name(), status == 0 ? null : status, summary, StringUtils.abbreviate(error, 2000), objectId, id);
    }

    /** A newly resolved row closes an older unknown or sent row for the same key. */
    private static void supersedeOpen(String key, long keepId) {
        HaloDb.update("UPDATE cloud.halo_outbox SET state = 'superseded' WHERE natural_key = ? AND id <> ? AND state IN ('planned','sent','unknown')", key, keepId);
    }

    private void finish(HaloWriteIntent intent, long id, String uuid, OutboxState state, String detail) {
        if (metrics != null) {
            metrics.counter("halopsa_outbox_writes_total", 1, "feature", intent.getFeature().id(), "state", state.name());
        }
        history.record("Outbox", intent.getNaturalKey(), intent.getFeature(), intent.getOperation() + " " + state.name(), detail, intent.getUserId(), id);
        if (state == OutboxState.unknown) {
            LOG.warn("Halo write {} is in an unknown state: {}", intent.getNaturalKey(), detail);
        }
    }

    /** Adds {@code id} to every object of a JSON array payload that has none (create converted to update). */
    static String withId(String payload, long id) {
        try {
            JsonNode n = MAPPER.readTree(payload);
            if (n.isArray()) {
                for (JsonNode o : (ArrayNode) n) {
                    if (o.isObject() && !((ObjectNode) o).has("id")) {
                        ((ObjectNode) o).put("id", id);
                    }
                }
                return n.toString();
            }
            if (n.isObject() && !n.has("id")) {
                ((ObjectNode) n).put("id", id);
                return n.toString();
            }
        } catch (java.io.IOException e) {
            LOG.warn("Cannot add the existing id to the payload: {}", e.getMessage());
        }
        return payload;
    }
}
