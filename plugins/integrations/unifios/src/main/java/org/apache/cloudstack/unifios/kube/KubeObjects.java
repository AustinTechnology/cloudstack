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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * The per-controller Kubernetes objects (DESIGN 3.3), built as gson trees. Property order is fixed, so the JSON is stable and golden-testable.
 * The StatefulSet is built without the image, {@code APP_VERSION} and the {@code uos.austincloud.com.au/} annotations the updater and sidecar own
 * (DESIGN 3.5); {@link #statefulSet} adds them.
 */
public final class KubeObjects {
    public static final String DOMAIN = "uos.austincloud.com.au";
    public static final String ANN_VERSION = DOMAIN + "/version";
    public static final String ANN_SPEC_HASH = DOMAIN + "/spec-hash";
    public static final String ANN_SUPERVISOR_HASH = DOMAIN + "/supervisor-hash";
    public static final String ANN_RESTARTED_AT = DOMAIN + "/restarted-at";
    public static final String ANN_CONSOLE_STATE = DOMAIN + "/console-state";
    public static final String ANN_UPDATE_STATUS = DOMAIN + "/update-status";
    public static final String LABEL_CONTROLLER = DOMAIN + "/controller";
    public static final String LABEL_OWNER = DOMAIN + "/owner";
    public static final String LABEL_MANAGED = DOMAIN + "/managed";
    public static final String OWNER_SELECTOR = LABEL_OWNER + "=cloudstack";
    /** UUIDv5 namespace for {@code UOS_UUID}: UUIDv5(DNS, "uos.austincloud.com.au"). */
    public static final UUID UOS_NAMESPACE = uuidV5(UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8"), DOMAIN);
    /** Ports the ingress forwards to a console (haproxy.cfg), and the apiserver pod proxy uses 443. */
    public static final int[] INGRESS_TCP_PORTS = {443, 11443, 8080, 8880, 8881, 8882, 5671, 8444, 9543, 28082};
    static final String[][] SEED_PATHS = {{"persistent", "persistent"}, {"var/log", "varlog"}, {"data", "data"}, {"srv", "srv"},
        {"etc/rabbitmq/ssl", "rabbitssl"}, {"var/lib/mongodb", "mongodb"}, {"var/lib/unifi", "unifi"}};
    public static final String SEED_SCRIPT = "for d in persistent var/log data srv etc/rabbitmq/ssl var/lib/mongodb var/lib/unifi; do\n"
            + "  if [ -z \"$(ls -A /seed/$d 2>/dev/null)\" ]; then mkdir -p /$d; cp -a /$d/. /seed/$d/; echo \"seeded /$d\"; fi\n"
            + "done\n"
            + "f=/seed/var/lib/unifi/system.properties\n"
            + "touch \"$f\"\n"
            + "if grep -q '^unifi.stun.port=' \"$f\"; then\n"
            + "  grep -q \"^unifi.stun.port=${STUN_PORT}\\$\" \"$f\" || sed -i \"s/^unifi.stun.port=.*/unifi.stun.port=${STUN_PORT}/\" \"$f\"\n"
            + "else\n"
            + "  echo \"unifi.stun.port=${STUN_PORT}\" >> \"$f\"\n"
            + "fi\n";

    private KubeObjects() {
    }

    // ------------------------------------------------------------------ small JSON helpers

    static JsonObject o(Object... kv) {
        JsonObject j = new JsonObject();
        for (int i = 0; i < kv.length; i += 2) {
            j.add((String) kv[i], el(kv[i + 1]));
        }
        return j;
    }

    static JsonArray a(Object... items) {
        JsonArray j = new JsonArray();
        for (Object i : items) {
            j.add(el(i));
        }
        return j;
    }

    private static JsonElement el(Object v) {
        if (v == null) {
            return com.google.gson.JsonNull.INSTANCE;
        }
        if (v instanceof JsonElement) {
            return (JsonElement) v;
        }
        if (v instanceof Boolean) {
            return new JsonPrimitive((Boolean) v);
        }
        if (v instanceof Number) {
            return new JsonPrimitive((Number) v);
        }
        return new JsonPrimitive(v.toString());
    }

    public static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** RFC 4122 version 5 UUID. The prototype found that {@code UOS_UUID} must be a v5 UUID. */
    public static UUID uuidV5(UUID namespace, String name) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(toBytes(namespace));
            md.update(name.getBytes(StandardCharsets.UTF_8));
            byte[] h = md.digest();
            h[6] = (byte) ((h[6] & 0x0f) | 0x50);
            h[8] = (byte) ((h[8] & 0x3f) | 0x80);
            long msb = 0;
            long lsb = 0;
            for (int i = 0; i < 8; i++) {
                msb = (msb << 8) | (h[i] & 0xff);
            }
            for (int i = 8; i < 16; i++) {
                lsb = (lsb << 8) | (h[i] & 0xff);
            }
            return new UUID(msb, lsb);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] toBytes(UUID u) {
        byte[] b = new byte[16];
        long m = u.getMostSignificantBits();
        long l = u.getLeastSignificantBits();
        for (int i = 0; i < 8; i++) {
            b[i] = (byte) (m >>> (8 * (7 - i)));
            b[8 + i] = (byte) (l >>> (8 * (7 - i)));
        }
        return b;
    }

    /** The {@code UOS_UUID} of a controller: UUIDv5(uos namespace, controller uuid). Computed once, at create. */
    public static String uosUuid(String controllerUuid) {
        return uuidV5(UOS_NAMESPACE, controllerUuid).toString();
    }

    // ------------------------------------------------------------------ labels and metadata

    private static JsonObject labels(ControllerSpec c, boolean managed) {
        JsonObject l = o("app.kubernetes.io/name", "uos", LABEL_CONTROLLER, c.controllerUuid, LABEL_OWNER, "cloudstack");
        if (managed) {
            l.addProperty(LABEL_MANAGED, "true");
        }
        return l;
    }

    private static JsonObject meta(ControllerSpec c, String name, boolean namespaced, boolean managed) {
        JsonObject m = o("name", name);
        if (namespaced) {
            m.addProperty("namespace", c.namespace);
        }
        m.add("labels", labels(c, managed));
        return m;
    }

    // ------------------------------------------------------------------ the objects

    public static JsonObject namespace(ControllerSpec c) {
        JsonObject m = meta(c, c.namespace, false, false);
        m.getAsJsonObject("labels").addProperty("pod-security.kubernetes.io/enforce", "privileged");
        return o("apiVersion", "v1", "kind", "Namespace", "metadata", m);
    }

    public static JsonObject serviceAccount(ControllerSpec c) {
        return o("apiVersion", "v1", "kind", "ServiceAccount", "metadata", meta(c, "uos", true, false), "automountServiceAccountToken", false);
    }

    public static JsonObject role(ControllerSpec c) {
        return o("apiVersion", "rbac.authorization.k8s.io/v1", "kind", "Role", "metadata", meta(c, "uos-self", true, false),
                "rules", a(o("apiGroups", a("apps"), "resources", a("statefulsets"), "resourceNames", a("uos"), "verbs", a("get", "patch"))));
    }

    public static JsonObject roleBinding(ControllerSpec c) {
        return o("apiVersion", "rbac.authorization.k8s.io/v1", "kind", "RoleBinding", "metadata", meta(c, "uos-self", true, false),
                "roleRef", o("apiGroup", "rbac.authorization.k8s.io", "kind", "Role", "name", "uos-self"),
                "subjects", a(o("kind", "ServiceAccount", "name", "uos", "namespace", c.namespace)));
    }

    public static JsonObject supervisorConfigMap(ControllerSpec c) {
        return o("apiVersion", "v1", "kind", "ConfigMap", "metadata", meta(c, "uos-supervisor", true, false), "data", o("uos-supervisor.js", c.supervisorJs));
    }

    public static JsonObject stunService(ControllerSpec c) {
        return o("apiVersion", "v1", "kind", "Service", "metadata", meta(c, "uos-stun", true, false),
                "spec", o("type", "NodePort", "externalTrafficPolicy", "Local", "selector", o("app.kubernetes.io/name", "uos"),
                        "ports", a(o("name", "stun", "port", c.stunPort, "targetPort", c.stunPort, "protocol", "UDP"))));
    }

    /** The publish gate (P1): the headless Service exists only once the console is claimed. Its existence gives the pod its DNS name. */
    public static JsonObject publishService(ControllerSpec c) {
        return o("apiVersion", "v1", "kind", "Service", "metadata", meta(c, "uos", true, false),
                "spec", o("clusterIP", "None", "selector", o("app.kubernetes.io/name", "uos"),
                        "ports", a(o("name", "https", "port", 443, "targetPort", 443, "protocol", "TCP"))));
    }

    public static JsonObject networkPolicy(ControllerSpec c) {
        JsonArray ingressPorts = new JsonArray();
        for (int p : INGRESS_TCP_PORTS) {
            ingressPorts.add(o("protocol", "TCP", "port", p));
        }
        JsonArray except = new JsonArray();
        except.add(c.podCidr);
        except.add(c.serviceCidr);
        if (c.vpcCidr != null) {
            except.add(c.vpcCidr);
        }
        JsonArray ingress = a(
                o("from", a(o("namespaceSelector", o("matchLabels", o("kubernetes.io/metadata.name", "uos-system")),
                        "podSelector", o("matchLabels", o("app", "uos-ingress")))), "ports", ingressPorts));
        // nodeCidr holds a comma-separated list: the node network and the control-plane tunnel addresses
        JsonArray proxyFrom = new JsonArray();
        if (c.nodeCidr != null) {
            for (String cidr : c.nodeCidr.split(",")) {
                proxyFrom.add(o("ipBlock", o("cidr", cidr.trim())));
            }
            ingress.add(o("from", proxyFrom, "ports", a(o("protocol", "TCP", "port", 443))));
        }
        ingress.add(o("from", a(o("ipBlock", o("cidr", "0.0.0.0/0"))), "ports", a(o("protocol", "UDP", "port", c.stunPort))));
        JsonArray egress = a(
                o("to", a(o("namespaceSelector", o("matchLabels", o("kubernetes.io/metadata.name", "kube-system")),
                        "podSelector", o("matchLabels", o("k8s-app", "kube-dns")))),
                        "ports", a(o("protocol", "UDP", "port", 53), o("protocol", "TCP", "port", 53))));
        if (c.nodeCidr != null) {
            egress.add(o("to", a(o("ipBlock", o("cidr", c.nodeCidr.split(",")[0].trim()))), "ports", a(o("protocol", "TCP", "port", 6443))));
        }
        egress.add(o("to", a(o("ipBlock", o("cidr", "0.0.0.0/0", "except", except)))));
        return o("apiVersion", "networking.k8s.io/v1", "kind", "NetworkPolicy", "metadata", meta(c, "uos", true, false),
                "spec", o("podSelector", o("matchLabels", o("app.kubernetes.io/name", "uos")), "policyTypes", a("Ingress", "Egress"),
                        "ingress", ingress, "egress", egress));
    }

    // ------------------------------------------------------------------ StatefulSet

    private static JsonObject mount(String name, String path, String subPath) {
        JsonObject m = o("name", name, "mountPath", path);
        if (subPath != null) {
            m.addProperty("subPath", subPath);
        }
        return m;
    }

    private static JsonArray stateMounts(String prefix) {
        JsonArray m = new JsonArray();
        for (String[] p : SEED_PATHS) {
            m.add(mount("state", prefix + "/" + p[0], p[1]));
        }
        return m;
    }

    /**
     * The plugin's desired StatefulSet without anything the updater or sidecar writes. {@code image} and {@code APP_VERSION} are empty strings and the
     * template carries no {@code uos.austincloud.com.au/} annotation, so its hash changes only when the plugin's own spec changes.
     */
    static JsonObject statefulSetCore(ControllerSpec c) {
        JsonObject seed = o("name", "seed", "image", "", "imagePullPolicy", "IfNotPresent", "command", a("bash", "-c"), "args", a(SEED_SCRIPT),
                "env", a(o("name", "STUN_PORT", "value", String.valueOf(c.stunPort))), "volumeMounts", seedMounts());
        JsonObject uos = o("name", "uos", "image", "", "imagePullPolicy", "IfNotPresent", "tty", true, "stdin", true,
                "command", a("bash", "-c", "mount -o remount,rw /sys/fs/cgroup && exec /root/uos-entrypoint.sh"),
                "env", a(o("name", "UOS_UUID", "value", c.uosUuid), o("name", "APP_VERSION", "value", ""), o("name", "APP_MODEL", "value", "UOSSERVER"),
                        o("name", "PRODUCT_NAME", "value", "UniFi OS Server"), o("name", "FIRMWARE_PLATFORM", "value", "linux-x64"),
                        o("name", "container", "value", "containerd")),
                "securityContext", o("capabilities", o("add", a("SYS_ADMIN", "NET_ADMIN", "NET_RAW")), "seccompProfile", o("type", "Unconfined"),
                        "appArmorProfile", o("type", "Unconfined")),
                "lifecycle", o("preStop", o("exec", o("command", a("sh", "-c", "kill -s RTMIN+3 1; sleep 100")))),
                "resources", o("requests", o("memory", c.ramRequestMb + "Mi", "cpu", c.cpuRequestMilli + "m"),
                        "limits", o("memory", c.ramLimitMb + "Mi", "cpu", c.cpuLimitMilli + "m")),
                "volumeMounts", uosMounts());
        JsonObject supervisor = o("name", "supervisor", "image", "", "imagePullPolicy", "IfNotPresent", "command", a("/usr/bin/node24", "/sidecar/uos-supervisor.js"),
                "env", a(o("name", "NODE_PATH", "value", "/usr/share/unifi-core/app/node_modules"), o("name", "PUBLIC_WEB_PORT", "value", "11443"),
                        o("name", "STS_NAME", "value", "uos"),
                        o("name", "UOS_RAM_MB", "valueFrom", o("resourceFieldRef", o("containerName", "uos", "resource", "limits.memory", "divisor", "1Mi"))),
                        o("name", "UOS_CPUS", "valueFrom", o("resourceFieldRef", o("containerName", "uos", "resource", "limits.cpu", "divisor", "1")))),
                "resources", o("requests", o("memory", "32Mi", "cpu", "10m"), "limits", o("memory", "128Mi")),
                "volumeMounts", a(mount("state", "/data", "data"), mount("sidecar", "/sidecar", null),
                        o("name", "sa-token", "mountPath", "/var/run/secrets/kubernetes.io/serviceaccount", "readOnly", true)));
        JsonArray volumes = a(
                o("name", "run", "emptyDir", o("medium", "Memory", "sizeLimit", "256Mi")),
                o("name", "runlock", "emptyDir", o("medium", "Memory", "sizeLimit", "16Mi")),
                o("name", "tmp", "emptyDir", o("medium", "Memory", "sizeLimit", "256Mi")),
                o("name", "sidecar", "configMap", o("name", "uos-supervisor")),
                o("name", "sa-token", "projected", o("sources", a(
                        o("serviceAccountToken", o("path", "token", "expirationSeconds", 3600)),
                        o("configMap", o("name", "kube-root-ca.crt", "items", a(o("key", "ca.crt", "path", "ca.crt")))),
                        o("downwardAPI", o("items", a(o("path", "namespace", "fieldRef", o("fieldPath", "metadata.namespace")))))))));
        JsonObject podSpec = o("serviceAccountName", "uos", "hostname", "uos", "enableServiceLinks", false, "terminationGracePeriodSeconds", 120,
                "initContainers", a(seed), "containers", a(uos, supervisor), "volumes", volumes);
        JsonObject template = o("metadata", o("labels", labels(c, false)), "spec", podSpec);
        JsonObject pvc = o("metadata", o("name", "state", "labels", labels(c, false)), "spec", o("accessModes", a("ReadWriteOnce"), "storageClassName", c.storageClass,
                "resources", o("requests", o("storage", c.volumeGb + "Gi"))));
        JsonObject spec = o("replicas", c.replicas, "serviceName", "uos", "podManagementPolicy", "OrderedReady",
                "persistentVolumeClaimRetentionPolicy", o("whenDeleted", "Retain", "whenScaled", "Retain"),
                "selector", o("matchLabels", o("app.kubernetes.io/name", "uos")), "template", template, "volumeClaimTemplates", a(pvc));
        return o("apiVersion", "apps/v1", "kind", "StatefulSet", "metadata", meta(c, "uos", true, true), "spec", spec);
    }

    private static JsonArray seedMounts() {
        return stateMounts("/seed");
    }

    private static JsonArray uosMounts() {
        JsonArray m = a(mount("run", "/run", null), mount("runlock", "/run/lock", null), mount("tmp", "/tmp", null));
        for (String[] p : SEED_PATHS) {
            m.add(mount("state", "/" + p[0], p[1]));
        }
        return m;
    }

    /** The hash of the plugin's own StatefulSet spec (replicas included). */
    public static String specHash(ControllerSpec c) {
        return sha256(statefulSetCore(c).toString());
    }

    public static String supervisorHash(ControllerSpec c) {
        return sha256(c.supervisorJs);
    }

    /**
     * The complete StatefulSet for a create or a replace.
     *
     * @param live the live StatefulSet when replacing: its container images, {@code APP_VERSION} and {@code uos.austincloud.com.au/} annotations
     *             (template and object) are copied so the updater's and the console's changes survive; null at create
     */
    public static JsonObject statefulSet(ControllerSpec c, JsonObject live) {
        JsonObject sts = statefulSetCore(c);
        JsonObject tpl = sts.getAsJsonObject("spec").getAsJsonObject("template");
        JsonObject tplMeta = tpl.getAsJsonObject("metadata");
        JsonObject tplAnn = new JsonObject();
        JsonObject objAnn = new JsonObject();
        JsonObject liveSpecTpl = null;
        if (live != null) {
            JsonObject lm = live.getAsJsonObject("metadata");
            if (lm.has("resourceVersion")) {
                sts.getAsJsonObject("metadata").add("resourceVersion", lm.get("resourceVersion"));
            }
            copyOwned(lm.getAsJsonObject("annotations"), objAnn);
            liveSpecTpl = live.getAsJsonObject("spec").getAsJsonObject("template");
            JsonObject lt = liveSpecTpl.getAsJsonObject("metadata");
            if (lt != null) {
                copyOwned(lt.getAsJsonObject("annotations"), tplAnn);
            }
        }
        String versionFromLive = liveEnv(liveSpecTpl, "APP_VERSION");
        String version = versionFromLive != null ? versionFromLive : c.version;
        if (live == null) {
            objAnn.addProperty(ANN_VERSION, c.version);
        }
        tplAnn.addProperty(ANN_SPEC_HASH, specHash(c));
        tplAnn.addProperty(ANN_SUPERVISOR_HASH, supervisorHash(c));
        tplMeta.add("annotations", tplAnn);
        if (objAnn.size() > 0) {
            sts.getAsJsonObject("metadata").add("annotations", objAnn);
        }
        JsonObject podSpec = tpl.getAsJsonObject("spec");
        for (String group : new String[] {"initContainers", "containers"}) {
            for (JsonElement e : podSpec.getAsJsonArray(group)) {
                JsonObject ct = e.getAsJsonObject();
                String liveImage = liveImage(liveSpecTpl, group, ct.get("name").getAsString());
                ct.addProperty("image", liveImage != null ? liveImage : c.registry + "/uosserver:" + version);
                if (ct.has("env")) {
                    for (JsonElement ev : ct.getAsJsonArray("env")) {
                        JsonObject env = ev.getAsJsonObject();
                        if ("APP_VERSION".equals(env.get("name").getAsString())) {
                            env.addProperty("value", version);
                        }
                    }
                }
            }
        }
        return sts;
    }

    private static void copyOwned(JsonObject from, JsonObject to) {
        if (from == null) {
            return;
        }
        for (String k : from.keySet()) {
            if (k.startsWith(DOMAIN + "/") && !k.equals(ANN_SPEC_HASH) && !k.equals(ANN_SUPERVISOR_HASH)) {
                to.add(k, from.get(k));
            }
        }
    }

    private static String liveImage(JsonObject liveTpl, String group, String name) {
        if (liveTpl == null || !liveTpl.has("spec")) {
            return null;
        }
        JsonObject spec = liveTpl.getAsJsonObject("spec");
        if (!spec.has(group)) {
            return null;
        }
        for (JsonElement e : spec.getAsJsonArray(group)) {
            JsonObject ct = e.getAsJsonObject();
            if (name.equals(ct.get("name").getAsString()) && ct.has("image")) {
                return ct.get("image").getAsString();
            }
        }
        return null;
    }

    private static String liveEnv(JsonObject liveTpl, String envName) {
        if (liveTpl == null || !liveTpl.has("spec")) {
            return null;
        }
        for (JsonElement e : liveTpl.getAsJsonObject("spec").getAsJsonArray("containers")) {
            JsonObject ct = e.getAsJsonObject();
            if (ct.has("env")) {
                for (JsonElement ev : ct.getAsJsonArray("env")) {
                    JsonObject env = ev.getAsJsonObject();
                    if (envName.equals(env.get("name").getAsString()) && env.has("value")) {
                        return env.get("value").getAsString();
                    }
                }
            }
        }
        return null;
    }
}
