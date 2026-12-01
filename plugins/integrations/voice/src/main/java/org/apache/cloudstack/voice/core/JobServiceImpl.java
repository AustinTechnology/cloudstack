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
package org.apache.cloudstack.voice.core;

import java.time.Instant;
import java.util.UUID;

import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Async vendor work. Every payload that is stored goes through {@link Redact} first. */
public class JobServiceImpl implements JobService {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public String start(String resourceType, String resourceUuid, String kind, Mode mode, String requestRedacted, Long userId) {
        String uuid = UUID.randomUUID().toString();
        VoiceDb.insert("INSERT INTO cloud.voice_job (uuid, resource_type, resource_uuid, kind, state, mode, request_redacted, steps_json, user_id, started) VALUES (?,?,?,?,?,?,?,?,?,?)",
                uuid, resourceType, resourceUuid, StringUtils.abbreviate(kind, 64), JobState.RUNNING.db(), mode == Mode.LIVE ? "live" : "dryrun",
                Redact.text(requestRedacted), "[]", userId, Instant.now());
        return uuid;
    }

    @Override
    public void step(String jobUuid, String step, String state) {
        VoiceDb.Row r = VoiceDb.queryOne("SELECT steps_json FROM cloud.voice_job WHERE uuid = ?", jobUuid);
        if (r == null) {
            return;
        }
        try {
            ArrayNode a = r.str("steps_json") == null ? MAPPER.createArrayNode() : (ArrayNode) MAPPER.readTree(r.str("steps_json"));
            ObjectNode s = a.addObject();
            s.put("step", step);
            s.put("state", state);
            s.put("at", Instant.now().toString());
            VoiceDb.update("UPDATE cloud.voice_job SET steps_json = ? WHERE uuid = ?", MAPPER.writeValueAsString(a), jobUuid);
        } catch (java.io.IOException | ClassCastException e) {
            throw new IllegalStateException("Cannot update the steps of job " + jobUuid, e);
        }
    }

    @Override
    public void vendorRef(String jobUuid, String vendorRef) {
        VoiceDb.update("UPDATE cloud.voice_job SET vendor_ref = ? WHERE uuid = ?", StringUtils.abbreviate(vendorRef, 128), jobUuid);
    }

    @Override
    public void finish(String jobUuid, JobState state, String result, String error) {
        VoiceDb.update("UPDATE cloud.voice_job SET state = ?, result = ?, error = ?, ended = ? WHERE uuid = ?", state.db(), Redact.text(result),
                StringUtils.abbreviate(Redact.text(error), 2000), state == JobState.RUNNING ? null : Instant.now(), jobUuid);
    }
}
