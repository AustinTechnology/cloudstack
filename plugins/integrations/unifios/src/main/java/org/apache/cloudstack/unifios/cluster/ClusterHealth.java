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
package org.apache.cloudstack.unifios.cluster;

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.unifios.core.ClusterRow;
import org.apache.cloudstack.unifios.core.Db;
import org.apache.cloudstack.unifios.core.Db.Row;
import org.apache.cloudstack.unifios.core.Sql;
import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeException;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Cluster health (DESIGN 3.1 step 5, 4.3): the API answers, the {@code uos-system} platform is Ready, and the tier ACL passes STUN. */
public final class ClusterHealth {
    public static final String[] PLATFORM_DEPLOYMENTS = {"uos-registry", "uos-updater", "uos-ingress"};

    /** Result of a health pass. */
    public static final class Result {
        public final String health;
        public final String detail;

        public Result(String health, String detail) {
            this.health = health;
            this.detail = detail;
        }
    }

    private ClusterHealth() {
    }

    /** Checks the API and the platform deployments. A KubeException means the API itself is down and is for the caller to count. */
    public static Result platform(KubeApi api) {
        api.get("/version");
        List<String> missing = new ArrayList<>();
        JsonObject list;
        try {
            list = api.get("/apis/apps/v1/namespaces/uos-system/deployments");
        } catch (KubeException e) {
            if (e.isNotFound() || e.status() == 403) {
                return new Result("degraded", "Cannot read the uos-system deployments (HTTP " + e.status() + ")");
            }
            throw e;
        }
        for (String want : PLATFORM_DEPLOYMENTS) {
            boolean ready = false;
            if (list.has("items")) {
                for (JsonElement e : list.getAsJsonArray("items")) {
                    JsonObject d = e.getAsJsonObject();
                    if (want.equals(d.getAsJsonObject("metadata").get("name").getAsString())) {
                        JsonObject st = d.getAsJsonObject("status");
                        int want1 = d.getAsJsonObject("spec").has("replicas") ? d.getAsJsonObject("spec").get("replicas").getAsInt() : 1;
                        int ok = st != null && st.has("readyReplicas") ? st.get("readyReplicas").getAsInt() : 0;
                        ready = ok >= Math.max(1, want1);
                    }
                }
            }
            if (!ready) {
                missing.add(want);
            }
        }
        return missing.isEmpty() ? new Result("ok", null) : new Result("degraded", "Platform not ready: " + String.join(", ", missing));
    }

    /**
     * True when the cluster tier lets UDP in across the whole STUN range (DESIGN 4.3, verify only). A tier with no ACL (not a VPC tier) passes.
     */
    public static boolean aclAllowsStun(ClusterRow c) {
        Row net = Db.queryOne(Sql.CS_NETWORK, c.networkId);
        if (net == null || net.lng("network_acl_id") == null) {
            return true;
        }
        for (Row r : Db.query(Sql.CS_ACL_UDP, c.networkId)) {
            String proto = r.str("protocol");
            if (proto == null || !("all".equalsIgnoreCase(proto) || "udp".equalsIgnoreCase(proto) || "17".equals(proto))) {
                continue;
            }
            Long start = r.lng("start_port");
            Long end = r.lng("end_port");
            if (start == null || end == null || (start <= c.stunPortStart && end >= c.stunPortEnd)) {
                return true;
            }
        }
        return false;
    }
}
