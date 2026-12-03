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

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.unifios.cluster.ClusterHealth;
import org.apache.cloudstack.unifios.core.Assets;
import org.apache.cloudstack.unifios.core.ClusterRow;
import org.apache.cloudstack.unifios.core.ControllerRow;
import org.apache.cloudstack.unifios.core.Db;
import org.apache.cloudstack.unifios.core.Db.Row;
import org.apache.cloudstack.unifios.core.Events;
import org.apache.cloudstack.unifios.core.NameRules;
import org.apache.cloudstack.unifios.core.OfferingRow;
import org.apache.cloudstack.unifios.core.Sql;
import org.apache.cloudstack.unifios.core.Status;
import org.apache.cloudstack.unifios.core.UniFiOSAlerts;
import org.apache.cloudstack.unifios.core.UniFiOSConfig;
import org.apache.cloudstack.unifios.kube.ControllerSpec;
import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeApiFactory;
import org.apache.cloudstack.unifios.kube.KubeException;
import org.apache.cloudstack.unifios.kube.KubeObjects;
import org.apache.cloudstack.unifios.kube.KubePaths;
import org.apache.cloudstack.unifios.setup.BackupStaging;
import org.apache.cloudstack.unifios.setup.SetupFailure;
import org.apache.cloudstack.unifios.setup.SetupJobs;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.user.Account;
import com.cloud.user.User;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.db.GlobalLock;
import com.google.gson.JsonObject;

/**
 * The reconcile loop (DESIGN 4): one thread, every {@code unifios.reconcile.interval} seconds, one management server at a time (a database
 * {@link GlobalLock}). Per cluster it reads five lists, then per controller it applies the objects, follows the pod's node with the STUN rule,
 * publishes a claimed console, derives the status and alerts. An error on one controller never stops the cycle. Objects it does not own are never
 * deleted; unknown objects with the owner label are reported once.
 */
public class Reconciler extends ManagerBase {
    private static final Logger LOG = LogManager.getLogger(Reconciler.class);
    private static final String LOCK = "unifios.reconcile";
    private static final int UNREACHABLE_AFTER = 3;
    private static final Duration HOURLY = Duration.ofHours(1);

    @Inject
    private KubeApiFactory kube;
    @Inject
    private PfGateway pf;
    @Inject
    private SetupJobs setup;
    @Inject
    private UniFiOSAlerts alerts;
    @Inject
    private Purger purger;
    @Inject
    private BackupStaging staging;

    private ScheduledExecutorService executor;
    private volatile boolean started;
    private final Map<Long, Tracker> trackers = new HashMap<>();
    private final Map<Long, Integer> clusterFailures = new HashMap<>();
    private final Map<Long, Integer> informFails = new HashMap<>();
    private final Map<Long, Instant> lastProbe = new HashMap<>();
    private final Map<Long, Integer> pfFails = new HashMap<>();
    private final Set<String> orphansReported = new HashSet<>();
    private Instant lastHourly = Instant.EPOCH;

    @Override
    public boolean start() {
        started = true;
        executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("UniFiOSReconcile"));
        scheduleNext(15_000);
        return true;
    }

    @Override
    public boolean stop() {
        started = false;
        if (executor != null) {
            executor.shutdownNow();
        }
        return true;
    }

    private void scheduleNext(long delayMs) {
        if (!started || executor.isShutdown()) {
            return;
        }
        executor.schedule(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                int interval = UniFiOSConfig.ReconcileInterval.value();
                try {
                    if (interval > 0) {
                        runCycle();
                    }
                } finally {
                    scheduleNext(interval > 0 ? interval * 1000L : 30_000L);
                }
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    /** One reconcile pass over every registered cluster. Skipped when another management server holds the lock. */
    public void runCycle() {
        GlobalLock lock = GlobalLock.getInternLock(LOCK);
        try {
            if (!lock.lock(0)) {
                return;
            }
            CallContext.register(User.UID_SYSTEM, Account.ACCOUNT_ID_SYSTEM);
            try {
                cycle();
            } finally {
                CallContext.unregister();
                lock.unlock();
            }
        } catch (RuntimeException e) {
            LOG.warn("UniFi OS reconcile pass failed: {}", e.getMessage(), e);
        } finally {
            lock.releaseRef();
        }
    }

    private void cycle() {
        Instant now = Instant.now();
        boolean hourly = Duration.between(lastHourly, now).compareTo(HOURLY) >= 0;
        Map<Long, OfferingRow> offerings = new HashMap<>();
        for (Row r : Db.query(Sql.OFFERING_LIST)) {
            OfferingRow o = OfferingRow.from(r);
            offerings.put(o.id, o);
        }
        String supervisorJs = Assets.read(Assets.SUPERVISOR_JS);
        for (Row r : Db.query(Sql.CLUSTER_LIST)) {
            ClusterRow cl = ClusterRow.from(r);
            try {
                reconcileCluster(cl, offerings, supervisorJs, now, hourly);
            } catch (RuntimeException e) {
                LOG.warn("UniFi OS cluster {} pass failed: {}", cl.name, e.getMessage(), e);
            }
        }
        if (hourly) {
            lastHourly = now;
            try {
                sweep(now);
            } catch (RuntimeException e) {
                LOG.warn("UniFi OS hourly sweep failed: {}", e.getMessage(), e);
            }
        }
    }

    // ------------------------------------------------------------------ one cluster

    private void reconcileCluster(ClusterRow cl, Map<Long, OfferingRow> offerings, String supervisorJs, Instant now, boolean hourly) {
        KubeApi api = kube.open(cl);
        ClusterSnapshot snap;
        try {
            snap = ClusterSnapshot.read(api);
            clusterFailures.remove(cl.id);
        } catch (KubeException e) {
            int n = clusterFailures.merge(cl.id, 1, Integer::sum);
            if (n >= UNREACHABLE_AFTER) {
                markUnreachable(cl, e);
            }
            return;
        }
        boolean aclOk = cl.aclOk;
        if (hourly || cl.lastReconcile == null) {
            aclOk = ClusterHealth.aclAllowsStun(cl);
            if (!aclOk) {
                alerts.once("cluster-acl/" + cl.uuid, "UniFi OS cluster " + cl.name + " is missing the STUN ACL rule",
                        "The tier ACL has no ingress allow for UDP " + cl.stunPortStart + "-" + cl.stunPortEnd);
            }
        }
        ClusterHealth.Result h;
        try {
            h = ClusterHealth.platform(api);
        } catch (KubeException e) {
            h = new ClusterHealth.Result("degraded", "Platform check failed: " + e.getMessage());
        }
        String health = !aclOk && "ok".equals(h.health) ? "degraded" : h.health;
        String detail = !aclOk ? "The tier ACL is missing the STUN rule" + (h.detail == null ? "" : "; " + h.detail) : h.detail;
        Db.update(Sql.CLUSTER_UPDATE_HEALTH, health, detail, aclOk ? 1 : 0, cl.id);
        cl.aclOk = aclOk;
        cl.health = health;

        List<NodeVm> vms = pf.nodeVms(cl.kubernetesClusterId, cl.networkId);
        List<PfRuleView> rules = pf.rulesOn(cl.ingressIpId);
        Row ipRow = Db.queryOne(Sql.CS_IP, cl.ingressIpId);
        String ingressIp = ipRow == null ? null : ipRow.str("public_ip_address");
        Set<String> known = new HashSet<>();
        for (Row r : Db.query(Sql.CTL_LIST_CLUSTER, cl.id)) {
            ControllerRow c = ControllerRow.from(r);
            known.add(c.uuid);
            OfferingRow o = offerings.get(c.offeringId);
            try {
                reconcileController(api, cl, c, o, snap, vms, rules, ingressIp, supervisorJs, now);
            } catch (RuntimeException e) {
                LOG.warn("UniFi OS controller {} pass failed: {}", c.name, e.getMessage(), e);
            }
        }
        for (JsonObject sts : snap.statefulSets.values()) {
            JsonObject labels = sts.getAsJsonObject("metadata").getAsJsonObject("labels");
            String uuid = labels != null && labels.has(KubeObjects.LABEL_CONTROLLER) ? labels.get(KubeObjects.LABEL_CONTROLLER).getAsString() : null;
            if (uuid != null && !known.contains(uuid) && orphansReported.add(uuid)) {
                alerts.once("orphan/" + uuid, "UniFi OS orphan objects on cluster " + cl.name,
                        "Namespace " + sts.getAsJsonObject("metadata").get("namespace").getAsString() + " carries controller " + uuid + ", which the database does not know. It is left alone.");
            }
        }
    }

    private void markUnreachable(ClusterRow cl, KubeException e) {
        if (!"unreachable".equals(cl.health)) {
            Db.update(Sql.CLUSTER_UPDATE_HEALTH, "unreachable", "The cluster API did not answer " + UNREACHABLE_AFTER + " times in a row (" + e.getClass().getSimpleName() + ")",
                    cl.aclOk ? 1 : 0, cl.id);
            alerts.once("cluster-down/" + cl.uuid, "UniFi OS cluster " + cl.name + " is unreachable", "The cluster API did not answer " + UNREACHABLE_AFTER + " times in a row.");
        }
        for (Row r : Db.query(Sql.CTL_LIST_CLUSTER, cl.id)) {
            Db.update(Sql.CTL_UPDATE_STATUS_DETAIL, "cluster unreachable", r.lng("id", 0));
        }
    }

    // ------------------------------------------------------------------ one controller

    void reconcileController(KubeApi api, ClusterRow cl, ControllerRow c, OfferingRow o, ClusterSnapshot snap, List<NodeVm> vms, List<PfRuleView> rules,
            String ingressIp, String supervisorJs, Instant now) {
        if (o == null) {
            LOG.warn("Controller {} references a missing offering", c.name);
            return;
        }
        Tracker tr = trackers.computeIfAbsent(c.id, k -> new Tracker());
        PodView pod = snap.pod(c.namespace);
        tr.observe(pod, snap.pvcPending(c.namespace), now);
        ControllerSpec spec = Specs.of(c, o, cl, supervisorJs);
        switch (c.state) {
            case "deleting":
                handleDeleting(api, cl, c, snap, pod);
                break;
            case "retained":
                persistStatus(c, StatusDeriver.derive(inputs(c, snap, pod, tr, now, StatusDeriver.Pf.OK, null, 0, cl)));
                return;
            case "purging":
                purger.step(api, cl, c, now);
                persistStatus(c, StatusDeriver.derive(inputs(c, snap, pod, tr, now, StatusDeriver.Pf.OK, null, 0, cl)));
                return;
            case "purged":
                return;
            default:
                handleActive(api, cl, c, spec, snap, pod, tr, vms, rules, ingressIp, now);
                break;
        }
    }

    private StatusDeriver.Inputs inputs(ControllerRow c, ClusterSnapshot snap, PodView pod, Tracker tr, Instant now, StatusDeriver.Pf pfState, String pfDetail,
            int informFailureCount, ClusterRow cl) {
        StatusDeriver.Inputs in = new StatusDeriver.Inputs();
        in.now = now;
        in.state = c.state;
        in.setupState = c.setupState;
        if ("failed".equals(c.setupState)) {
            Row last = Db.queryOne(Sql.EVENT_LAST_OF_TYPE, c.id, Events.SETUP_FAILED);
            in.setupFailure = last == null ? null : SetupFailure.fromEvent(last.str("description"));
        }
        in.setupStarted = c.setupStarted;
        in.setupTimeout = Duration.ofMinutes(UniFiOSConfig.SetupTimeoutMinutes.value());
        ConsoleState console = ConsoleState.parse(snap.stsAnnotation(c.namespace, KubeObjects.ANN_CONSOLE_STATE));
        in.console = console;
        in.update = UpdateStatus.parse(snap.stsAnnotation(c.namespace, KubeObjects.ANN_UPDATE_STATUS));
        in.consoleEverAnswered = c.lastSeenConsole != null || console != null;
        in.hasRunBefore = c.runningSince != null;
        in.liveReplicas = snap.liveReplicas(c.namespace);
        in.pod = pod;
        in.runningVersion = console != null && console.version != null ? console.version : imageTag(pod);
        in.informFailures = informFailureCount;
        in.pf = pfState;
        in.pfDetail = pfDetail;
        in.aclOk = cl.aclOk;
        in.tracker = tr;
        in.creatingDetail = creatingDetail(c, pod);
        return in;
    }

    private static String creatingDetail(ControllerRow c, PodView pod) {
        if ("running".equals(c.setupState) && c.statusDetail != null && !c.statusDetail.isBlank()) {
            return c.statusDetail;
        }
        if (pod == null) {
            return "Creating the Kubernetes objects";
        }
        if (!pod.ready) {
            return pod.waitingReason != null ? "Preparing the image (" + pod.waitingReason + ")" : "Starting the console";
        }
        return "Setting up the console";
    }

    private static String imageTag(PodView pod) {
        if (pod == null || pod.image == null) {
            return null;
        }
        int i = pod.image.lastIndexOf(':');
        return i < 0 ? null : pod.image.substring(i + 1);
    }

    // ------------------------------------------------------------------ creating / active

    private void handleActive(KubeApi api, ClusterRow cl, ControllerRow c, ControllerSpec spec, ClusterSnapshot snap, PodView pod, Tracker tr, List<NodeVm> vms,
            List<PfRuleView> rules, String ingressIp, Instant now) {
        // 1-2. objects and the StatefulSet
        Integer nodePort = c.stunNodePort;
        try {
            Integer np = applyObjects(api, spec, snap, c);
            tr.applySucceeded();
            if (np != null) {
                nodePort = np;
            }
        } catch (KubeException e) {
            tr.applyFailed();
            LOG.warn("Applying the objects of {} failed: {}", c.name, e.getMessage());
        }
        if (nodePort != null && !nodePort.equals(c.stunNodePort)) {
            Db.update(Sql.CTL_UPDATE_NODEPORT, nodePort, c.id);
            c.stunNodePort = nodePort;
        }
        // 3. setup job
        if ("pending".equals(c.setupState) && pod != null && pod.ready) {
            setup.submit(c, cl);
        } else if ("running".equals(c.setupState) && !setup.isRunning(c.id) && pod != null && pod.ready) {
            setup.submit(c, cl);
        }
        // 4. publish gate
        ConsoleState console = ConsoleState.parse(snap.stsAnnotation(c.namespace, KubeObjects.ANN_CONSOLE_STATE));
        boolean claimed = "completed".equals(c.setupState) && (console == null || console.isSetup);
        if (claimed && !snap.hasPublishService(c.namespace)) {
            try {
                api.apply(KubePaths.of(KubeObjects.publishService(spec)), KubeObjects.publishService(spec));
                Db.update(Sql.CTL_UPDATE_PUBLISHED, 1, c.id);
                c.published = true;
                Events.record(c.id, Events.PUBLISHED, "Published " + NameRules.hostname(c.name, cl.baseDomain));
            } catch (KubeException e) {
                LOG.warn("Publishing {} failed: {}", c.name, e.getMessage());
            }
        } else if (!claimed && snap.hasPublishService(c.namespace)) {
            api.delete(KubePaths.service(c.namespace, "uos"));
            Db.update(Sql.CTL_UPDATE_PUBLISHED, 0, c.id);
            c.published = false;
            Events.record(c.id, Events.UNPUBLISHED, "Unpublished: the console is not claimed");
        }
        // 5. STUN rule
        StatusDeriver.Pf pfState = StatusDeriver.Pf.OK;
        String pfDetail = null;
        if (pod != null && pod.nodeName != null && !pod.nodeName.equals(c.nodeName) && pod.isRunning()) {
            if (c.nodeName != null) {
                Events.record(c.id, Events.POD_MOVED, "The pod moved from " + c.nodeName + " to " + pod.nodeName);
            }
            Db.update(Sql.CTL_UPDATE_PF, c.pfRuleId, pod.nodeName, c.id);
            c.nodeName = pod.nodeName;
        }
        PfPointer.Observation ob = new PfPointer.Observation();
        ob.controllerUuid = c.uuid;
        ob.recordedRuleId = c.pfRuleId;
        ob.stunPort = c.stunPort;
        ob.nodePort = c.stunNodePort;
        ob.pod = pod;
        ob.nodeVm = pod == null || pod.nodeName == null ? null : NodeVm.resolve(pod.nodeName, snap.nodeInternalIps.get(pod.nodeName), vms);
        ob.rulesOnIp = rules;
        PfPointer.Plan plan = PfPointer.plan(ob);
        switch (plan.action) {
            case CONFLICT:
                pfState = StatusDeriver.Pf.CONFLICT;
                pfDetail = plan.detail;
                break;
            case NODE_VM_MISSING:
                pfState = StatusDeriver.Pf.NODE_VM_MISSING;
                pfDetail = plan.detail;
                alerts.once("pf-node/" + c.uuid, "UniFi OS " + c.name + ": " + plan.detail, plan.detail);
                break;
            case CREATE:
            case REPOINT:
            case REAPPLY:
                pfState = runPf(c, cl, plan, ob);
                break;
            case WAIT:
                if (pod != null && pod.isRunning() && c.stunNodePort == null) {
                    pfState = StatusDeriver.Pf.MISSING;
                }
                break;
            default:
                pfFails.remove(c.id);
                break;
        }
        // 6. inform probe, 7. versions
        int informFailureCount = probeInform(c, cl, ingressIp, now);
        trackVersions(c, snap, pod);
        if (console != null && console.connected && c.lastSeenConsole == null) {
            Db.update(Sql.CTL_UPDATE_SEEN, now, now, c.id);
            c.lastSeenConsole = now;
            c.runningSince = now;
        }
        // 8. status
        StatusDeriver.Inputs in = inputs(c, snap, pod, tr, now, pfState, pfDetail, informFailureCount, cl);
        StatusDeriver.Result res = StatusDeriver.derive(in);
        if (res.status == Status.STOPPED && "active".equals(c.state)) {
            Events.record(c.id, Events.DRIFT_CORRECTED, "The StatefulSet was scaled to zero and is restored to one");
        }
        persistStatus(c, res);
    }

    /**
     * Creates the Namespace, ServiceAccount, Role, RoleBinding, ConfigMap, NetworkPolicy and STUN Service with server-side apply, then the
     * StatefulSet (DESIGN 3.5). Returns the NodePort Kubernetes assigned to the STUN Service.
     */
    Integer applyObjects(KubeApi api, ControllerSpec spec, ClusterSnapshot snap, ControllerRow c) {
        JsonObject[] objs = {KubeObjects.namespace(spec), KubeObjects.serviceAccount(spec), KubeObjects.role(spec), KubeObjects.roleBinding(spec),
            KubeObjects.supervisorConfigMap(spec), KubeObjects.networkPolicy(spec)};
        for (JsonObject o : objs) {
            api.apply(KubePaths.of(o), o);
        }
        JsonObject stun = KubeObjects.stunService(spec);
        JsonObject applied = api.apply(KubePaths.of(stun), stun);
        Integer nodePort = null;
        if (applied.has("spec") && applied.getAsJsonObject("spec").has("ports")) {
            JsonObject p = applied.getAsJsonObject("spec").getAsJsonArray("ports").get(0).getAsJsonObject();
            if (p.has("nodePort")) {
                nodePort = p.get("nodePort").getAsInt();
            }
        }
        JsonObject live = snap.statefulSets.get(spec.namespace);
        String path = KubePaths.statefulSet(spec.namespace, "uos");
        if (live == null) {
            api.create(KubePaths.statefulSets(spec.namespace), KubeObjects.statefulSet(spec, null));
            Events.record(c.id, Events.OBJECTS_APPLIED, "Kubernetes objects created in " + spec.namespace);
            return nodePort;
        }
        if (needsReplace(live, spec)) {
            try {
                JsonObject fresh = api.get(path);
                api.put(path, KubeObjects.statefulSet(spec, fresh));
                if (!"retained".equals(c.state)) {
                    Events.record(c.id, Events.DRIFT_CORRECTED, "StatefulSet replaced to match the platform's spec");
                }
            } catch (KubeException e) {
                if (!e.isConflict()) {
                    throw e;
                }
                // The updater wrote in between: try again next cycle.
            }
        }
        return nodePort;
    }

    /** True when the live StatefulSet no longer matches the plugin's spec hash, the supervisor hash or the replica count. */
    static boolean needsReplace(JsonObject live, ControllerSpec spec) {
        JsonObject s = live.getAsJsonObject("spec");
        int replicas = s.has("replicas") ? s.get("replicas").getAsInt() : 1;
        JsonObject meta = s.getAsJsonObject("template").getAsJsonObject("metadata");
        JsonObject ann = meta == null ? null : meta.getAsJsonObject("annotations");
        String liveSpec = ann != null && ann.has(KubeObjects.ANN_SPEC_HASH) ? ann.get(KubeObjects.ANN_SPEC_HASH).getAsString() : null;
        String liveSup = ann != null && ann.has(KubeObjects.ANN_SUPERVISOR_HASH) ? ann.get(KubeObjects.ANN_SUPERVISOR_HASH).getAsString() : null;
        return replicas != spec.replicas || !KubeObjects.specHash(spec).equals(liveSpec) || !KubeObjects.supervisorHash(spec).equals(liveSup);
    }

    private StatusDeriver.Pf runPf(ControllerRow c, ClusterRow cl, PfPointer.Plan plan, PfPointer.Observation ob) {
        PfPointer.Outcome out = PfPointer.execute(plan, ob, pf, cl.ingressIpId, cl.networkId, cl.uuid);
        if (out.ok) {
            pfFails.remove(c.id);
            if (out.ruleId != null && !out.ruleId.equals(c.pfRuleId)) {
                Db.update(Sql.CTL_UPDATE_PF, out.ruleId, ob.pod.nodeName, c.id);
                c.pfRuleId = out.ruleId;
                Events.record(c.id, Events.PF_REPOINTED, out.oldRuleId == null ? "STUN rule " + out.ruleId + " created for node " + ob.pod.nodeName
                        : "STUN rule " + out.oldRuleId + " -> " + out.ruleId + " (node " + ob.pod.nodeName + ")");
            }
            return StatusDeriver.Pf.OK;
        }
        int n = pfFails.merge(c.id, 1, Integer::sum);
        if (n == 1 || n == 3) {
            Events.record(c.id, Events.PF_FAILED, "Updating the STUN rule failed (" + out.error + ")");
        }
        if (out.ruleId != null && !out.ruleId.equals(c.pfRuleId) && plan.action != PfPointer.Action.REAPPLY) {
            // CloudStack kept the new row: remember it so the next cycle re-applies rather than adds a second one.
            Db.update(Sql.CTL_UPDATE_PF, out.ruleId, ob.pod.nodeName, c.id);
            c.pfRuleId = out.ruleId;
        }
        return n >= 3 ? StatusDeriver.Pf.FAILING : StatusDeriver.Pf.OK;
    }

    private int probeInform(ControllerRow c, ClusterRow cl, String ingressIp, Instant now) {
        if (!c.published || ingressIp == null) {
            informFails.remove(c.id);
            return 0;
        }
        Instant last = lastProbe.get(c.id);
        if (last != null && Duration.between(last, now).getSeconds() < UniFiOSConfig.InformProbeInterval.value()) {
            return informFails.getOrDefault(c.id, 0);
        }
        lastProbe.put(c.id, now);
        int status = informStatus(ingressIp, 8080, NameRules.hostname(c.name, cl.baseDomain));
        if (status == 400) {
            informFails.remove(c.id);
            return 0;
        }
        return informFails.merge(c.id, 1, Integer::sum);
    }

    /** {@code GET /inform} with the console's Host header straight at the ingress IP. HTTP 400 means it reached the console (DESIGN 4.5). 0 on a failure. */
    static int informStatus(String ip, int port, String host) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), 3000);
            s.setSoTimeout(5000);
            OutputStream out = s.getOutputStream();
            out.write(("GET /inform HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
            String line = in.readLine();
            if (line == null) {
                return 0;
            }
            String[] parts = line.split(" ");
            return parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
        } catch (java.io.IOException | NumberFormatException e) {
            return 0;
        }
    }

    private void trackVersions(ControllerRow c, ClusterSnapshot snap, PodView pod) {
        ConsoleState console = ConsoleState.parse(snap.stsAnnotation(c.namespace, KubeObjects.ANN_CONSOLE_STATE));
        UpdateStatus upd = UpdateStatus.parse(snap.stsAnnotation(c.namespace, KubeObjects.ANN_UPDATE_STATUS));
        String running = console != null && console.version != null ? console.version : imageTag(pod);
        String net = console != null && console.networkVersion != null ? console.networkVersion : c.networkVersion;
        String us = upd == null ? null : upd.describe();
        if (!Objects.equals(running == null ? c.versionRunning : running, c.versionRunning) || !Objects.equals(net, c.networkVersion) || !Objects.equals(us, c.updateStatus)) {
            if (upd != null && !Objects.equals(us, c.updateStatus)) {
                switch (String.valueOf(upd.phase)) {
                    case "requested":
                        Events.record(c.id, Events.UPDATE_REQUESTED, "Update requested: " + upd.describe());
                        break;
                    case "rolled":
                        Events.record(c.id, Events.UPDATE_ROLLED, "Update rolled out: " + upd.describe());
                        break;
                    case "rejected":
                        Events.record(c.id, Events.UPDATE_REJECTED, "Update rejected: " + upd.describe());
                        break;
                    default:
                        break;
                }
            }
            if (upd != null && running != null && upd.version != null && upd.version.equals(running) && c.versionRunning != null && !running.equals(c.versionRunning)) {
                Events.record(c.id, Events.UPDATE_COMPLETED, "Update completed: " + c.versionRunning + " -> " + running);
            }
            Db.update(Sql.CTL_UPDATE_VERSIONS, running == null ? c.versionRunning : running, net, us, c.id);
            if (running != null) {
                c.versionRunning = running;
            }
            c.networkVersion = net;
            c.updateStatus = us;
        }
    }

    private void persistStatus(ControllerRow c, StatusDeriver.Result res) {
        String label = res.status.label();
        boolean changed = !label.equals(c.status);
        if (changed || !Objects.equals(res.detail, c.statusDetail)) {
            Db.update(Sql.CTL_UPDATE_STATUS, label, res.detail, changed ? Instant.now() : c.statusSince, c.id);
        }
        if (changed) {
            Events.record(c.id, Events.STATUS_CHANGED, c.status + " -> " + label + (res.detail == null ? "" : " (" + res.detail + ")"));
            c.status = label;
        }
        alerts.controllerStatus("controller/" + c.uuid, res.status, c.name, domainName(c.domainId), res.detail);
    }

    private String domainName(long domainId) {
        Row d = Db.queryOne(Sql.CS_DOMAIN, domainId);
        return d == null ? null : d.str("name");
    }

    // ------------------------------------------------------------------ deleting

    private void handleDeleting(KubeApi api, ClusterRow cl, ControllerRow c, ClusterSnapshot snap, PodView pod) {
        if (snap.hasPublishService(c.namespace)) {
            api.delete(KubePaths.service(c.namespace, "uos"));
            Events.record(c.id, Events.UNPUBLISHED, "Unpublished for deletion");
        }
        if (c.pfRuleId != null) {
            try {
                PfRuleView r = pf.find(c.pfRuleId);
                if (r != null && !"Revoke".equalsIgnoreCase(r.state)) {
                    pf.revoke(c.pfRuleId);
                    pf.apply(cl.ingressIpId);
                }
                Db.update(Sql.CTL_UPDATE_PF, null, c.nodeName, c.id);
                c.pfRuleId = null;
            } catch (RuntimeException e) {
                LOG.warn("Revoking the STUN rule of {} failed: {}", c.name, e.getMessage());
                return;
            }
        }
        if (snap.statefulSets.containsKey(c.namespace) && snap.liveReplicas(c.namespace) != null && snap.liveReplicas(c.namespace) != 0) {
            JsonObject patch = new JsonObject();
            JsonObject spec = new JsonObject();
            spec.addProperty("replicas", 0);
            patch.add("spec", spec);
            api.mergePatch(KubePaths.statefulSet(c.namespace, "uos"), patch);
        }
        if (pod == null && "failed".equals(c.setupState)) {
            // The setup never finished, so there is no customer data to keep and no devices were adopted: purge now, and the name is not quarantined.
            Db.update(Sql.CTL_UPDATE_STATE, "purging", c.id);
            c.state = "purging";
            Events.record(c.id, Events.PURGE_STARTED, "The setup never finished, so nothing is kept: purging now");
        } else if (pod == null) {
            Db.update(Sql.CTL_UPDATE_STATE, "retained", c.id);
            c.state = "retained";
            Db.update(Sql.CTL_UPDATE_STATUS, Status.STOPPED.label(), "Deleted, kept until purge", Instant.now(), c.id);
            Events.record(c.id, Events.STATUS_CHANGED, "Deleting -> Stopped (retained)");
            c.status = Status.STOPPED.label();
        }
    }

    // ------------------------------------------------------------------ hourly

    private void sweep(Instant now) {
        staging.sweep();
        Db.update(Sql.CTL_WIPE_STALE_PASSWORDS, now.minus(Duration.ofHours(24)));
        for (Row r : Db.query(Sql.RET_DUE)) {
            long controllerId = r.lng("controller_id", 0);
            Row cr = Db.queryOne(Sql.CTL_BY_ID, controllerId);
            if (cr != null) {
                Db.update(Sql.CTL_UPDATE_STATE, "purging", controllerId);
                Events.record(controllerId, Events.PURGE_STARTED, "The retention period ended: purging");
            }
        }
        for (Row r : Db.query(Sql.CLUSTER_LIST)) {
            ClusterRow cl = ClusterRow.from(r);
            try {
                orphanRules(cl);
            } catch (RuntimeException e) {
                LOG.warn("Orphan rule sweep of {} failed: {}", cl.name, e.getMessage());
            }
        }
    }

    /** Revokes rules tagged with a controller that is unknown or purged, inside the STUN range only. Untagged rules are never touched. */
    private void orphanRules(ClusterRow cl) {
        List<Long> doomed = new ArrayList<>();
        for (PfRuleView rule : pf.rulesOn(cl.ingressIpId)) {
            if (rule.controllerTag == null || !"udp".equalsIgnoreCase(rule.protocol) || rule.sourceStart < cl.stunPortStart || rule.sourceEnd > cl.stunPortEnd
                    || "Revoke".equalsIgnoreCase(rule.state)) {
                continue;
            }
            Row c = Db.queryOne(Sql.CTL_BY_UUID, rule.controllerTag);
            if (c == null || "purged".equals(c.str("state"))) {
                doomed.add(rule.id);
            }
        }
        if (doomed.isEmpty()) {
            return;
        }
        for (Long id : doomed) {
            pf.revoke(id);
        }
        pf.apply(cl.ingressIpId);
        alerts.once("orphan-pf/" + cl.uuid, "UniFi OS removed orphan STUN rules on " + cl.name, doomed.size() + " rule(s) tagged with an unknown or purged controller were revoked.");
    }
}
