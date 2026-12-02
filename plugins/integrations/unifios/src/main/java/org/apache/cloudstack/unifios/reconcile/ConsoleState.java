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

/** The sidecar's {@code console-state} annotation (DESIGN 4.5): {@code {connected, isSetup, version, networkVersion, deviceState, at}}. */
public final class ConsoleState {
    public boolean connected;
    public boolean isSetup;
    public String version;
    public String networkVersion;
    public String deviceState;
    public Instant at;

    /** Returns null for a missing or unreadable annotation. */
    public static ConsoleState parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            ConsoleState c = new ConsoleState();
            c.connected = bool(o, "connected");
            c.isSetup = bool(o, "isSetup");
            c.version = PodView.str(o, "version");
            c.networkVersion = PodView.str(o, "networkVersion");
            c.deviceState = PodView.str(o, "deviceState");
            String at = PodView.str(o, "at");
            c.at = at == null ? null : Instant.parse(at);
            return c;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean bool(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() && o.get(k).getAsBoolean();
    }
}
