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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeObjects;
import org.apache.cloudstack.unifios.kube.KubePaths;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** The read-only part of a reconcile cycle: five list calls per cluster (DESIGN 4.1), indexed by namespace. */
public final class ClusterSnapshot {
    public final Map<String, JsonObject> statefulSets = new HashMap<>();
    public final Map<String, List<JsonObject>> pods = new HashMap<>();
    public final Map<String, Map<String, JsonObject>> services = new HashMap<>();
    public final Map<String, JsonObject> pvcs = new HashMap<>();
    public final Map<String, String> nodeInternalIps = new HashMap<>();

    public static ClusterSnapshot read(KubeApi api) {
        ClusterSnapshot s = new ClusterSnapshot();
        for (JsonObject o : items(api.list(KubePaths.ALL_STATEFULSETS, KubeObjects.OWNER_SELECTOR))) {
            s.statefulSets.put(ns(o), o);
        }
        for (JsonObject o : items(api.list(KubePaths.ALL_PODS, KubeObjects.OWNER_SELECTOR))) {
            s.pods.computeIfAbsent(ns(o), k -> new ArrayList<>()).add(o);
        }
        for (JsonObject o : items(api.list(KubePaths.ALL_SERVICES, KubeObjects.OWNER_SELECTOR))) {
            s.services.computeIfAbsent(ns(o), k -> new HashMap<>()).put(name(o), o);
        }
        for (JsonObject o : items(api.list(KubePaths.ALL_PVCS, KubeObjects.OWNER_SELECTOR))) {
            s.pvcs.put(ns(o), o);
        }
        for (JsonObject n : items(api.list(KubePaths.NODES, null))) {
            String ip = internalIp(n);
            if (ip != null) {
                s.nodeInternalIps.put(name(n), ip);
            }
        }
        return s;
    }

    public static List<JsonObject> items(JsonObject list) {
        List<JsonObject> out = new ArrayList<>();
        if (list.has("items")) {
            for (JsonElement e : list.getAsJsonArray("items")) {
                out.add(e.getAsJsonObject());
            }
        }
        return out;
    }

    static String ns(JsonObject o) {
        return o.getAsJsonObject("metadata").get("namespace").getAsString();
    }

    static String name(JsonObject o) {
        return o.getAsJsonObject("metadata").get("name").getAsString();
    }

    static String internalIp(JsonObject node) {
        JsonObject st = node.getAsJsonObject("status");
        if (st == null || !st.has("addresses")) {
            return null;
        }
        for (JsonElement e : st.getAsJsonArray("addresses")) {
            JsonObject a = e.getAsJsonObject();
            if ("InternalIP".equals(a.get("type").getAsString())) {
                return a.get("address").getAsString();
            }
        }
        return null;
    }

    /** The pod {@code uos-0} of the controller's namespace, or null. */
    public PodView pod(String namespace) {
        List<JsonObject> l = pods.get(namespace);
        if (l == null) {
            return null;
        }
        for (JsonObject p : l) {
            if ("uos-0".equals(name(p))) {
                return PodView.from(p);
            }
        }
        return null;
    }

    public boolean pvcPending(String namespace) {
        JsonObject p = pvcs.get(namespace);
        if (p == null || !p.has("status")) {
            return false;
        }
        JsonObject st = p.getAsJsonObject("status");
        return st.has("phase") && "Pending".equals(st.get("phase").getAsString());
    }

    /** A STS annotation, or null. */
    public String stsAnnotation(String namespace, String key) {
        JsonObject s = statefulSets.get(namespace);
        if (s == null) {
            return null;
        }
        JsonObject ann = s.getAsJsonObject("metadata").getAsJsonObject("annotations");
        return ann != null && ann.has(key) ? ann.get(key).getAsString() : null;
    }

    public Integer liveReplicas(String namespace) {
        JsonObject s = statefulSets.get(namespace);
        if (s == null) {
            return null;
        }
        JsonObject spec = s.getAsJsonObject("spec");
        return spec != null && spec.has("replicas") ? spec.get("replicas").getAsInt() : 1;
    }

    /** The NodePort the cluster assigned to {@code uos-stun}, or null. */
    public Integer stunNodePort(String namespace) {
        Map<String, JsonObject> m = services.get(namespace);
        JsonObject svc = m == null ? null : m.get("uos-stun");
        if (svc == null || !svc.has("spec")) {
            return null;
        }
        JsonObject spec = svc.getAsJsonObject("spec");
        if (!spec.has("ports")) {
            return null;
        }
        for (JsonElement e : spec.getAsJsonArray("ports")) {
            JsonObject p = e.getAsJsonObject();
            if (p.has("nodePort")) {
                return p.get("nodePort").getAsInt();
            }
        }
        return null;
    }

    public boolean hasPublishService(String namespace) {
        Map<String, JsonObject> m = services.get(namespace);
        return m != null && m.containsKey("uos");
    }
}
