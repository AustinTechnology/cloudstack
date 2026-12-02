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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.apache.cloudstack.unifios.cluster.ClusterHealth;
import org.apache.cloudstack.unifios.core.ClusterRow;
import org.apache.cloudstack.unifios.core.ControllerRow;
import org.apache.cloudstack.unifios.core.OfferingRow;
import org.apache.cloudstack.unifios.kube.ControllerSpec;
import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeException;
import org.apache.cloudstack.unifios.kube.KubeObjects;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** The pure parts of the reconcile cycle: the snapshot, the replace decision and the platform health check. */
public class ReconcileSupportTest {

    /** Answers {@code get} from a fixed map of path to JSON. */
    static final class FakeApi implements KubeApi {
        final java.util.Map<String, String> answers = new java.util.HashMap<>();
        final List<String> calls = new ArrayList<>();

        @Override
        public JsonObject get(String path) {
            calls.add("GET " + path);
            String a = answers.get(path);
            if (a == null) {
                throw new KubeException(404, "not found");
            }
            return JsonParser.parseString(a).getAsJsonObject();
        }

        @Override
        public JsonObject list(String path, String selector) {
            calls.add("LIST " + path + " " + selector);
            String a = answers.get(path);
            return JsonParser.parseString(a == null ? "{\"items\":[]}" : a).getAsJsonObject();
        }

        @Override
        public JsonObject create(String path, JsonObject body) {
            return body;
        }

        @Override
        public JsonObject apply(String path, JsonObject body) {
            return body;
        }

        @Override
        public JsonObject put(String path, JsonObject body) {
            return body;
        }

        @Override
        public JsonObject mergePatch(String path, JsonObject patch) {
            return patch;
        }

        @Override
        public void delete(String path) {
        }

        @Override
        public Reply proxy(String ns, String pod, String scheme, int port, String method, String path, String ct, Supplier<java.io.InputStream> body, long len, int timeout) {
            return new Reply(200, "{}".getBytes(), "application/json");
        }
    }

    private static ControllerSpec spec() {
        ControllerRow c = new ControllerRow();
        c.name = "alpha";
        c.namespace = "uos-alpha";
        c.uuid = "11111111-2222-3333-4444-555555555555";
        c.uosUuid = KubeObjects.uosUuid(c.uuid);
        c.versionRequested = "5.1.42";
        c.state = "active";
        c.stunPort = 3480;
        OfferingRow o = new OfferingRow();
        o.ramLimitMb = 2048;
        o.ramRequestMb = 1200;
        o.cpuLimitMilli = 2000;
        o.cpuRequestMilli = 250;
        o.volumeGb = 20;
        ClusterRow cl = new ClusterRow();
        cl.registryPull = "localhost:30500";
        cl.podCidr = "10.244.0.0/16";
        cl.serviceCidr = "10.96.0.0/12";
        return Specs.of(c, o, cl, "// js");
    }

    @Test
    public void specsFollowTheStateAndTheOffering() {
        ControllerSpec s = spec();
        assertEquals(1, s.replicas);
        assertEquals(2048, s.ramLimitMb);
        assertEquals("localhost:30500/uosserver:5.1.42", s.image());
        assertTrue(Specs.wantsPod("creating") && Specs.wantsPod("active"));
        assertFalse(Specs.wantsPod("deleting") || Specs.wantsPod("retained") || Specs.wantsPod("purging"));
    }

    @Test
    public void aStatefulSetIsReplacedOnlyWhenItsHashOrReplicasDrift() {
        ControllerSpec s = spec();
        JsonObject live = KubeObjects.statefulSet(s, null);
        assertFalse("identical spec: nothing to do", Reconciler.needsReplace(live, s));
        ControllerSpec bigger = spec();
        bigger.ramLimitMb = 4096;
        assertTrue("a changed spec is replaced", Reconciler.needsReplace(live, bigger));
        ControllerSpec stopped = spec();
        stopped.replicas = 0;
        assertTrue("retained means zero replicas", Reconciler.needsReplace(live, stopped));
        ControllerSpec newSupervisor = spec();
        newSupervisor.supervisorJs = "// a new sidecar";
        assertTrue("a changed sidecar script rolls the pod deliberately", Reconciler.needsReplace(live, newSupervisor));
        ControllerSpec newVersion = spec();
        newVersion.version = "5.1.99";
        assertFalse("the plugin never touches the image after create", Reconciler.needsReplace(live, newVersion));
    }

    @Test
    public void snapshotIndexesTheFiveLists() {
        FakeApi api = new FakeApi();
        api.answers.put("/apis/apps/v1/statefulsets", "{\"items\":[{\"metadata\":{\"name\":\"uos\",\"namespace\":\"uos-alpha\",\"annotations\":{\"" + KubeObjects.ANN_CONSOLE_STATE
                + "\":\"{}\"}},\"spec\":{\"replicas\":0}}]}");
        api.answers.put("/api/v1/pods", "{\"items\":[{\"metadata\":{\"name\":\"uos-0\",\"namespace\":\"uos-alpha\"},\"spec\":{\"nodeName\":\"w1\"},\"status\":{\"phase\":\"Running\"}}]}");
        api.answers.put("/api/v1/services", "{\"items\":[{\"metadata\":{\"name\":\"uos-stun\",\"namespace\":\"uos-alpha\"},\"spec\":{\"ports\":[{\"nodePort\":31494}]}},"
                + "{\"metadata\":{\"name\":\"uos\",\"namespace\":\"uos-alpha\"},\"spec\":{}}]}");
        api.answers.put("/api/v1/persistentvolumeclaims", "{\"items\":[{\"metadata\":{\"name\":\"state-uos-0\",\"namespace\":\"uos-alpha\"},\"status\":{\"phase\":\"Pending\"}}]}");
        api.answers.put("/api/v1/nodes", "{\"items\":[{\"metadata\":{\"name\":\"w1\"},\"status\":{\"addresses\":[{\"type\":\"InternalIP\",\"address\":\"172.31.1.10\"}]}}]}");
        ClusterSnapshot s = ClusterSnapshot.read(api);
        assertEquals("w1", s.pod("uos-alpha").nodeName);
        assertEquals(Integer.valueOf(0), s.liveReplicas("uos-alpha"));
        assertEquals(Integer.valueOf(31494), s.stunNodePort("uos-alpha"));
        assertTrue(s.hasPublishService("uos-alpha"));
        assertTrue(s.pvcPending("uos-alpha"));
        assertEquals("172.31.1.10", s.nodeInternalIps.get("w1"));
        assertEquals("{}", s.stsAnnotation("uos-alpha", KubeObjects.ANN_CONSOLE_STATE));
        assertTrue("the lists are filtered to objects this plugin owns", api.calls.contains("LIST /apis/apps/v1/statefulsets uos.austincloud.com.au/owner=cloudstack"));
        assertEquals(null, s.pod("uos-other"));
    }

    @Test
    public void platformHealthNeedsTheThreeDeploymentsReady() {
        FakeApi api = new FakeApi();
        api.answers.put("/version", "{\"gitVersion\":\"v1.37.3\"}");
        api.answers.put("/apis/apps/v1/namespaces/uos-system/deployments", deployments(1, 1, 1));
        assertEquals("ok", ClusterHealth.platform(api).health);
        api.answers.put("/apis/apps/v1/namespaces/uos-system/deployments", deployments(1, 0, 1));
        ClusterHealth.Result r = ClusterHealth.platform(api);
        assertEquals("degraded", r.health);
        assertEquals("Platform not ready: uos-updater", r.detail);
        api.answers.remove("/apis/apps/v1/namespaces/uos-system/deployments");
        assertEquals("degraded", ClusterHealth.platform(api).health);
    }

    @Test(expected = KubeException.class)
    public void aClusterThatCannotAnswerVersionIsNotMerelyDegraded() {
        ClusterHealth.platform(new FakeApi());
    }

    private static String deployments(int registry, int updater, int ingress) {
        return "{\"items\":[" + dep("uos-registry", registry) + "," + dep("uos-updater", updater) + "," + dep("uos-ingress", ingress) + "]}";
    }

    private static String dep(String name, int ready) {
        return "{\"metadata\":{\"name\":\"" + name + "\"},\"spec\":{\"replicas\":1},\"status\":{\"readyReplicas\":" + ready + "}}";
    }
}
