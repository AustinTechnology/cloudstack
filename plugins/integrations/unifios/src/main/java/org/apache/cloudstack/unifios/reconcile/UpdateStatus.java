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
package org.apache.cloudstack.unifios.reconcile;

import java.time.Instant;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** The updater's {@code update-status} annotation (DESIGN 5.1): {@code {phase, version, from, source, at, detail}}. */
public final class UpdateStatus {
    public String phase;
    public String version;
    public String from;
    public String source;
    public Instant at;
    public String detail;

    /** Returns null for a missing annotation or free text from an older updater. */
    public static UpdateStatus parse(String json) {
        if (json == null || json.isBlank() || !json.trim().startsWith("{")) {
            return null;
        }
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            UpdateStatus u = new UpdateStatus();
            u.phase = PodView.str(o, "phase");
            u.version = PodView.str(o, "version");
            u.from = PodView.str(o, "from");
            u.source = PodView.str(o, "source");
            u.detail = PodView.str(o, "detail");
            String at = PodView.str(o, "at");
            u.at = at == null ? null : Instant.parse(at);
            return u;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public boolean inFlight() {
        return "requested".equals(phase) || "importing".equals(phase) || "rolled".equals(phase);
    }

    /** A human string for {@code updatestatus}. */
    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append(phase == null ? "unknown" : phase);
        if (from != null && version != null) {
            sb.append(": ").append(from).append(" -> ").append(version);
        } else if (version != null) {
            sb.append(": ").append(version);
        }
        if (source != null) {
            sb.append(" (").append(source).append(')');
        }
        if (detail != null && !detail.isBlank()) {
            sb.append(" - ").append(detail);
        }
        return sb.toString();
    }
}
