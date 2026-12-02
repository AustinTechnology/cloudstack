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
package org.apache.cloudstack.unifios.kube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

import org.junit.Test;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The per-controller objects against golden JSON (DESIGN 3.3). To refresh the goldens after a deliberate change, run with
 * {@code -Dunifios.golden.write=true} and review the diff.
 */
public class KubeObjectsGoldenTest {
    private static final String DIR = "/org/apache/cloudstack/unifios/golden/";

    private static String pretty(JsonElement e) {
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(e) + "\n";
    }

    private void golden(String name, JsonObject actual) throws IOException {
        String got = pretty(actual);
        if (Boolean.getBoolean("unifios.golden.write")) {
            Path out = Paths.get("src/test/resources" + DIR + name);
            Files.createDirectories(out.getParent());
            Files.write(out, got.getBytes(StandardCharsets.UTF_8));
        }
        if (Boolean.getBoolean("unifios.golden.write")) {
            return;
        }
        try (InputStream in = KubeObjectsGoldenTest.class.getResourceAsStream(DIR + name)) {
            assertTrue("missing golden " + name, in != null);
            assertEquals(name, new String(in.readAllBytes(), StandardCharsets.UTF_8), got);
        }
    }

    @Test
    public void namespace() throws IOException {
        golden("namespace.json", KubeObjects.namespace(Fixtures.spec()));
    }

    @Test
    public void serviceAccountRoleAndBinding() throws IOException {
        golden("serviceaccount.json", KubeObjects.serviceAccount(Fixtures.spec()));
        golden("role.json", KubeObjects.role(Fixtures.spec()));
        golden("rolebinding.json", KubeObjects.roleBinding(Fixtures.spec()));
    }

    @Test
    public void supervisorConfigMap() throws IOException {
        golden("configmap.json", KubeObjects.supervisorConfigMap(Fixtures.spec()));
    }

    @Test
    public void networkPolicy() throws IOException {
        golden("networkpolicy.json", KubeObjects.networkPolicy(Fixtures.spec()));
    }

    @Test
    public void stunAndPublishServices() throws IOException {
        golden("service-stun.json", KubeObjects.stunService(Fixtures.spec()));
        golden("service-publish.json", KubeObjects.publishService(Fixtures.spec()));
    }

    @Test
    public void statefulSetAtCreate() throws IOException {
        golden("statefulset.json", KubeObjects.statefulSet(Fixtures.spec(), null));
    }

    @Test
    public void everyObjectCarriesTheOwnerLabelThePlatformUsesToFindThem() {
        ControllerSpec s = Fixtures.spec();
        for (JsonObject o : new JsonObject[] {KubeObjects.namespace(s), KubeObjects.serviceAccount(s), KubeObjects.role(s), KubeObjects.roleBinding(s),
            KubeObjects.supervisorConfigMap(s), KubeObjects.networkPolicy(s), KubeObjects.stunService(s), KubeObjects.publishService(s), KubeObjects.statefulSet(s, null)}) {
            JsonObject labels = o.getAsJsonObject("metadata").getAsJsonObject("labels");
            assertEquals("cloudstack", labels.get(KubeObjects.LABEL_OWNER).getAsString());
            assertEquals(s.controllerUuid, labels.get(KubeObjects.LABEL_CONTROLLER).getAsString());
        }
        JsonObject sts = KubeObjects.statefulSet(s, null);
        assertEquals("true", sts.getAsJsonObject("metadata").getAsJsonObject("labels").get(KubeObjects.LABEL_MANAGED).getAsString());
    }

    @Test
    public void theSetupConsoleGetsNoKubernetesCredential() {
        JsonObject pod = KubeObjects.statefulSet(Fixtures.spec(), null).getAsJsonObject("spec").getAsJsonObject("template").getAsJsonObject("spec");
        assertEquals("uos", pod.get("serviceAccountName").getAsString());
        for (JsonElement c : pod.getAsJsonArray("containers")) {
            JsonObject ct = c.getAsJsonObject();
            boolean mountsToken = false;
            if (ct.has("volumeMounts")) {
                for (JsonElement m : ct.getAsJsonArray("volumeMounts")) {
                    mountsToken |= "sa-token".equals(m.getAsJsonObject().get("name").getAsString());
                }
            }
            assertEquals(ct.get("name").getAsString(), "supervisor".equals(ct.get("name").getAsString()), mountsToken);
        }
        assertTrue(KubeObjects.serviceAccount(Fixtures.spec()).get("automountServiceAccountToken").getAsBoolean() == false);
    }

    @Test
    public void uosUuidIsAVersion5Uuid() {
        // RFC 4122 test vector: UUIDv5(DNS, "python.org")
        UUID dns = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");
        assertEquals("886313e1-3b8a-5372-9b90-0c9aee199e5d", KubeObjects.uuidV5(dns, "python.org").toString());
        String u = KubeObjects.uosUuid("11111111-2222-3333-4444-555555555555");
        assertEquals(5, UUID.fromString(u).version());
        assertEquals(u, KubeObjects.uosUuid("11111111-2222-3333-4444-555555555555"));
        assertNotEquals(u, KubeObjects.uosUuid("11111111-2222-3333-4444-555555555556"));
    }

    @Test
    public void specHashIgnoresImageAndVersionButNotTheSpec() {
        ControllerSpec a = Fixtures.spec();
        ControllerSpec b = Fixtures.spec();
        b.version = "5.1.99";
        assertEquals("a version bump alone never changes the hash: the updater owns the image", KubeObjects.specHash(a), KubeObjects.specHash(b));
        b.replicas = 0;
        assertNotEquals(KubeObjects.specHash(a), KubeObjects.specHash(b));
        ControllerSpec c = Fixtures.spec();
        c.ramLimitMb = 4096;
        assertNotEquals(KubeObjects.specHash(a), KubeObjects.specHash(c));
    }

    @Test
    public void aReplaceKeepsWhatTheUpdaterAndTheConsoleWrote() {
        ControllerSpec s = Fixtures.spec();
        JsonObject live = KubeObjects.statefulSet(s, null);
        live.getAsJsonObject("metadata").addProperty("resourceVersion", "777");
        live.getAsJsonObject("metadata").getAsJsonObject("annotations").addProperty(KubeObjects.ANN_VERSION, "5.1.43");
        live.getAsJsonObject("metadata").getAsJsonObject("annotations").addProperty(KubeObjects.ANN_CONSOLE_STATE, "{\"connected\":true}");
        JsonObject liveTpl = live.getAsJsonObject("spec").getAsJsonObject("template");
        liveTpl.getAsJsonObject("metadata").getAsJsonObject("annotations").addProperty(KubeObjects.ANN_RESTARTED_AT, "2026-12-02T00:00:00Z");
        for (String group : new String[] {"initContainers", "containers"}) {
            for (JsonElement e : liveTpl.getAsJsonObject("spec").getAsJsonArray(group)) {
                JsonObject ct = e.getAsJsonObject();
                ct.addProperty("image", "localhost:30500/uosserver:5.1.43");
                if (ct.has("env")) {
                    for (JsonElement ev : ct.getAsJsonArray("env")) {
                        if ("APP_VERSION".equals(ev.getAsJsonObject().get("name").getAsString())) {
                            ev.getAsJsonObject().addProperty("value", "5.1.43");
                        }
                    }
                }
            }
        }
        s.ramLimitMb = 3072;
        JsonObject next = KubeObjects.statefulSet(s, live);
        assertEquals("777", next.getAsJsonObject("metadata").get("resourceVersion").getAsString());
        JsonObject ann = next.getAsJsonObject("metadata").getAsJsonObject("annotations");
        assertEquals("5.1.43", ann.get(KubeObjects.ANN_VERSION).getAsString());
        assertTrue(ann.has(KubeObjects.ANN_CONSOLE_STATE));
        JsonObject tplAnn = next.getAsJsonObject("spec").getAsJsonObject("template").getAsJsonObject("metadata").getAsJsonObject("annotations");
        assertEquals("2026-12-02T00:00:00Z", tplAnn.get(KubeObjects.ANN_RESTARTED_AT).getAsString());
        assertEquals(KubeObjects.specHash(s), tplAnn.get(KubeObjects.ANN_SPEC_HASH).getAsString());
        JsonObject pod = next.getAsJsonObject("spec").getAsJsonObject("template").getAsJsonObject("spec");
        for (String group : new String[] {"initContainers", "containers"}) {
            for (JsonElement e : pod.getAsJsonArray(group)) {
                assertEquals("localhost:30500/uosserver:5.1.43", e.getAsJsonObject().get("image").getAsString());
            }
        }
        assertTrue(next.toString().contains("\"APP_VERSION\",\"value\":\"5.1.43\""));
        // and the new RAM limit is in
        assertTrue(next.toString().contains("3072Mi"));
    }

    @Test
    public void theGoldenFilesParse() throws IOException {
        org.junit.Assume.assumeFalse(Boolean.getBoolean("unifios.golden.write"));
        try (InputStream in = KubeObjectsGoldenTest.class.getResourceAsStream(DIR + "statefulset.json")) {
            JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
