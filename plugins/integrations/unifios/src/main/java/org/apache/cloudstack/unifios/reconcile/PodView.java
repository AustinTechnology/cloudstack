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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** The few facts the reconciler needs from a pod object. */
public final class PodView {
    public String name;
    public String phase;
    public String nodeName;
    public boolean terminating;
    public boolean ready;
    /** Reason of a PodScheduled=False condition, for example {@code Unschedulable}. */
    public String unschedulableReason;
    /** Waiting reason of the {@code uos} container (or an init container), for example {@code CrashLoopBackOff}, {@code ImagePullBackOff}. */
    public String waitingReason;
    public int restartCount;
    /** The image of the uos container, for the version fallback. */
    public String image;

    public boolean isRunning() {
        return "Running".equals(phase) && !terminating;
    }

    public static PodView from(JsonObject pod) {
        PodView v = new PodView();
        JsonObject meta = pod.getAsJsonObject("metadata");
        v.name = str(meta, "name");
        v.terminating = meta.has("deletionTimestamp");
        JsonObject spec = pod.getAsJsonObject("spec");
        v.nodeName = spec == null ? null : str(spec, "nodeName");
        JsonObject st = pod.getAsJsonObject("status");
        if (st != null) {
            v.phase = str(st, "phase");
            JsonArray conds = st.getAsJsonArray("conditions");
            if (conds != null) {
                for (JsonElement e : conds) {
                    JsonObject c = e.getAsJsonObject();
                    String type = str(c, "type");
                    boolean on = "True".equals(str(c, "status"));
                    if ("Ready".equals(type)) {
                        v.ready = on;
                    } else if ("PodScheduled".equals(type) && !on) {
                        v.unschedulableReason = str(c, "reason");
                    }
                }
            }
            scanContainers(v, st.getAsJsonArray("initContainerStatuses"));
            scanContainers(v, st.getAsJsonArray("containerStatuses"));
        }
        return v;
    }

    private static void scanContainers(PodView v, JsonArray arr) {
        if (arr == null) {
            return;
        }
        for (JsonElement e : arr) {
            JsonObject c = e.getAsJsonObject();
            JsonObject state = c.getAsJsonObject("state");
            if (state != null && state.has("waiting")) {
                String reason = str(state.getAsJsonObject("waiting"), "reason");
                if (reason != null && !"PodInitializing".equals(reason) && !"ContainerCreating".equals(reason)) {
                    v.waitingReason = reason;
                }
            }
            if ("uos".equals(str(c, "name"))) {
                v.restartCount = c.has("restartCount") ? c.get("restartCount").getAsInt() : 0;
                v.image = str(c, "image");
            }
        }
    }

    static String str(JsonObject o, String k) {
        return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : null;
    }
}
