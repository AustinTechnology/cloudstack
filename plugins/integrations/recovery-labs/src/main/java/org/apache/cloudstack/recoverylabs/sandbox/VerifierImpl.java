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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.RlModel.Lab;
import org.apache.cloudstack.recoverylabs.core.RlModel.RunVm;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.sandbox.CheckScripts.Outcome;
import org.apache.cloudstack.recoverylabs.sandbox.CheckScripts.Plan;
import org.apache.cloudstack.recoverylabs.spi.ResourceLog;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckResult;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VerifierRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.cloudstack.recoverylabs.spi.Verifier;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The verifier (DESIGN 6.2): one full clone of the {@code rl-verifier} template per run, with exactly one NIC on the lab VLAN, driven only through the
 * QEMU guest agent. It has no management NIC and no default route, so nothing bridges the lab VLAN to a routed network. A check never throws: a failed
 * or unrunnable check is a {@link CheckResult} that did not pass.
 */
public class VerifierImpl implements Verifier {
    private static final Logger LOG = LogManager.getLogger(VerifierImpl.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    private SandboxStore store;
    @Inject
    private RlStore rlStore;
    @Inject
    private TargetResolver targets;
    @Inject
    private PveApiFactory pve;
    @Inject
    private ResourceLog log;
    private Clock clock = Clock.systemUTC();
    private PveVms.Sleeper sleeper = PveVms.REAL_SLEEPER;
    private IntSupplier bootSeconds = () -> SandboxConfig.VerifierBootSeconds.value();

    public VerifierImpl() {
    }

    public VerifierImpl(SandboxStore store, RlStore rlStore, TargetResolver targets, PveApiFactory pve, ResourceLog log, Clock clock, PveVms.Sleeper sleeper,
            IntSupplier bootSeconds) {
        this.store = store;
        this.rlStore = rlStore;
        this.targets = targets;
        this.pve = pve;
        this.log = log;
        this.clock = clock;
        this.sleeper = sleeper;
        this.bootSeconds = bootSeconds;
    }

    private PveVms vms(TargetRef target) {
        return new PveVms(pve.open(target), sleeper, clock);
    }

    // ---------------------------------------------------------------- create

    @Override
    public VerifierRef create(RunRef run, VlanLease lease) {
        if (lease.vlan <= 0 || !store.holdsLease(run.id, lease.vlan)) {
            throw new CloudRuntimeException("Run " + run.id + " does not hold lab VLAN " + lease.vlan + ": no verifier is created without it");
        }
        Lab lab = targets.labOfJob(run.jobId);
        TargetRef target = targets.target(lab);
        String bridge = LabNetworkImpl.bridgeOf(target);
        JsonNode spec = labSpec(lab);
        int templateId = spec.has("template") ? spec.get("template").asInt() : templateOf(target);
        PveVms vms = vms(target);
        PveVms.VmInfo template = vms.vms().get(templateId);
        if (template == null) {
            throw new CloudRuntimeException("The rl-verifier template (VMID " + templateId + ") does not exist on target " + target.name);
        }
        if (!template.template) {
            throw new CloudRuntimeException("VM " + templateId + " is not a template: the verifier is cloned only from a template");
        }
        String node = StringUtils.defaultIfBlank(lab.nodeAffinity, template.node);
        List<Integer> free = vms.freeIdsFromTop(target);
        if (free.isEmpty()) {
            throw new CloudRuntimeException("No free VMID is left in the lab range of target " + target.name);
        }
        VerifierId id = null;
        long row = 0;
        CloudRuntimeException last = null;
        for (int attempt = 0; attempt < Math.min(3, free.size()); attempt++) {
            VerifierId candidate = new VerifierId(target.id, node, String.valueOf(free.get(attempt)), run.id);
            long candidateRow = log.intend(run, ResourceKind.VERIFIER_VM, candidate.extRef());
            Map<String, String> form = new LinkedHashMap<>();
            form.put("newid", candidate.vmid);
            form.put("name", VerifierId.vmName(run.id));
            form.put("full", "1");
            form.put("target", node);
            String pool = target.config.get(TargetConfig.POOL);
            if (StringUtils.isNotBlank(pool)) {
                form.put("pool", pool);
            }
            if (spec.has("storage")) {
                form.put("storage", spec.get("storage").asText());
            }
            String upid;
            try {
                upid = PveVms.upid(vms.api().post(PveVms.vmPath(template.node, String.valueOf(templateId), "clone"), form));
            } catch (CloudRuntimeException e) {
                // refused before anything was created (most often the VMID was taken meanwhile): try the next id
                log.failed(candidateRow, e.getMessage());
                last = e;
                continue;
            }
            // the clone is accepted: the VM may exist from here on, so a failure removes it and keeps the row open when that fails
            id = candidate;
            row = candidateRow;
            try {
                vms.waitTask(template.node, upid, 300, "Cloning the verifier");
                log.created(row);
            } catch (CloudRuntimeException e) {
                destroyAfterFailure(vms, id, row, e);
                throw new CloudRuntimeException("Cloning the verifier failed: " + e.getMessage(), e);
            }
            break;
        }
        if (id == null) {
            throw new CloudRuntimeException("Cannot start the verifier clone: " + (last == null ? "" : last.getMessage()), last);
        }
        try {
            configure(vms, target, id, spec, bridge, lease.vlan);
            Map<String, String> none = new LinkedHashMap<>();
            vms.waitTask(id.node, PveVms.upid(vms.api().post(PveVms.vmPath(id.node, id.vmid, "status/start"), none)), 120, "Starting the verifier");
            GuestExec exec = new GuestExec(vms);
            if (!exec.agentAnswers(id.node, id.vmid, bootSeconds.getAsInt())) {
                throw new CloudRuntimeException("The verifier's guest agent did not answer within " + bootSeconds.getAsInt() + " s: is qemu-guest-agent in the rl-verifier template?");
            }
            proveOneNic(exec, id);
        } catch (RuntimeException e) {
            destroyAfterFailure(vms, id, row, e);
            throw e instanceof CloudRuntimeException ? e : new CloudRuntimeException("Verifier setup failed: " + e.getMessage(), e);
        }
        VerifierRef ref = new VerifierRef();
        ref.id = id.toString();
        ref.node = id.node;
        ref.address = "";
        LOG.info("Run {}: verifier VM {} on {} is on lab VLAN {}", run.id, id.vmid, id.node, lease.vlan);
        return ref;
    }

    private static JsonNode labSpec(Lab lab) {
        if (StringUtils.isBlank(lab.verifier)) {
            return MAPPER.createObjectNode();
        }
        try {
            JsonNode n = MAPPER.readTree(lab.verifier);
            return n.isObject() ? n : MAPPER.createObjectNode();
        } catch (java.io.IOException e) {
            return MAPPER.createObjectNode();
        }
    }

    private static int templateOf(TargetRef target) {
        String v = target.config.get(TargetConfig.VERIFIER_TEMPLATE);
        if (StringUtils.isBlank(v)) {
            throw new CloudRuntimeException("Target " + target.name + " has no rl-verifier template (" + TargetConfig.VERIFIER_TEMPLATE + ")");
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new CloudRuntimeException("Target " + target.name + ": " + TargetConfig.VERIFIER_TEMPLATE + " is not a VMID: " + v);
        }
    }

    /** One NIC on the lab bridge and tag, small, not started at boot, no protection, tagged for the sweeper. Then the isolation rule is checked again. */
    private void configure(PveVms vms, TargetRef target, VerifierId id, JsonNode spec, String bridge, int vlan) {
        JsonNode cfg = vms.config(id.node, id.vmid);
        Map<String, String> nics = NicRules.nics(cfg);
        String first = nics.isEmpty() ? "virtio" : nics.values().iterator().next();
        Map<String, String> form = new LinkedHashMap<>();
        form.put("net0", NicRules.retag(first, bridge, vlan));
        List<String> drop = new ArrayList<>();
        for (String k : nics.keySet()) {
            if (!k.equals("net0")) {
                drop.add(k);
            }
        }
        if (!drop.isEmpty()) {
            form.put("delete", String.join(",", drop));
        }
        form.put("cores", String.valueOf(spec.path("cpu").asInt(1)));
        form.put("memory", String.valueOf(spec.path("ram").asInt(1024)));
        form.put("onboot", "0");
        form.put("protection", "0");
        form.put("agent", "1");
        String tag = StringUtils.defaultIfBlank(target.config.get(TargetConfig.TAG), "recoverylabs");
        form.put("tags", tag);
        vms.api().put(PveVms.vmPath(id.node, id.vmid, "config"), form);
        JsonNode after = vms.config(id.node, id.vmid);
        Map<String, String> now = NicRules.nics(after);
        if (now.size() != 1) {
            throw new CloudRuntimeException("The verifier VM has " + now.size() + " NICs, not exactly one");
        }
        String problem = NicRules.firstProblem(after, bridge, vlan);
        if (problem != null) {
            throw new CloudRuntimeException("The verifier is not on the lab VLAN: " + problem);
        }
    }

    /** From inside: exactly one non-loopback interface, brought up, no address, no default route. */
    private void proveOneNic(GuestExec exec, VerifierId id) {
        String text = "N=$(ls /sys/class/net | grep -vc '^lo$')\necho \"RL_NICS=$N\"\nIF=$(ls /sys/class/net | grep -v '^lo$' | head -n1)\n"
                + "ip link set \"$IF\" up\nip -4 addr flush dev \"$IF\" 2>/dev/null\nip route del default 2>/dev/null\necho \"RL_IF=$IF\"\n"
                + "echo \"RL_ROUTES=$(ip route show default | wc -l)\"\nexit 0\n";
        Outcome o = exec.run(id.node, id.vmid, new Plan("/bin/sh", text, 30, out -> CheckResult.pass("")));
        java.util.regex.Matcher nics = java.util.regex.Pattern.compile("(?m)^RL_NICS=(\\d+)").matcher(o.out);
        java.util.regex.Matcher routes = java.util.regex.Pattern.compile("(?m)^RL_ROUTES=(\\d+)").matcher(o.out);
        int n = nics.find() ? Integer.parseInt(nics.group(1)) : -1;
        int r = routes.find() ? Integer.parseInt(routes.group(1)) : -1;
        if (n != 1) {
            throw new CloudRuntimeException("From inside, the verifier sees " + n + " network interface(s), not exactly one");
        }
        if (r != 0) {
            throw new CloudRuntimeException("The verifier still has a default route");
        }
    }

    private void destroyAfterFailure(PveVms vms, VerifierId id, long row, Exception why) {
        try {
            if (deleteVerifier(vms, id)) {
                log.deleted(row);
            }
        } catch (RuntimeException e) {
            LOG.warn("Could not remove the half-built verifier {} ({}): {}", id, why.getMessage(), e.getMessage());
        }
    }

    // ---------------------------------------------------------------- run

    @Override
    public CheckResult run(VerifierRef verifier, CheckSpec check) {
        try {
            CheckResult r = runCheck(verifier, check);
            r.output = r.output == null ? null : CheckScripts.cap(r.output);
            return r;
        } catch (IllegalArgumentException e) {
            return CheckResult.fail("The check is not valid: " + e.getMessage());
        } catch (RuntimeException e) {
            return CheckResult.fail("The verifier could not run the check: " + StringUtils.abbreviate(e.getMessage(), 300));
        }
    }

    private CheckResult runCheck(VerifierRef verifier, CheckSpec check) {
        String type = check.type == null ? "" : check.type.toLowerCase(java.util.Locale.ROOT);
        if ("heartbeat".equals(type)) {
            return CheckResult.skip("heartbeat is answered by the restore driver, not the verifier");
        }
        VerifierId id = VerifierId.parse(verifier.id);
        TargetRef target = targets.byId(id.targetId);
        PveVms vms = vms(target);
        GuestExec exec = new GuestExec(vms);
        boolean guest = "guest".equalsIgnoreCase(check.where);
        if (guest && !"script".equals(type)) {
            return CheckResult.fail("where=guest is only for script checks");
        }
        Plan plan;
        if ("script".equals(type)) {
            plan = scriptPlan(check, guest);
        } else {
            plan = CheckScripts.plan(check);
        }
        if (guest) {
            RunVm vm = labVm(id.runId, check.vmName);
            PveVms.requireLabVmid(target, vm.labVmid);
            if (!exec.agentAnswers(vm.labNode, vm.labVmid, 5)) {
                return CheckResult.fail("The guest agent of " + check.vmName + " did not answer");
            }
            return plan.judge.judge(exec.run(vm.labNode, vm.labVmid, plan));
        }
        CheckResult addr = ensureAddress(exec, id, verifier, check);
        if (addr != null) {
            return addr;
        }
        return plan.judge.judge(exec.run(id.node, id.vmid, plan));
    }

    private Plan scriptPlan(CheckSpec check, boolean guest) {
        String name = check.params.get("script");
        if (StringUtils.isBlank(name)) {
            throw new IllegalArgumentException("A script check needs params.script, the name of a stored script");
        }
        Integer version = null;
        String v = check.params.get("version");
        if (StringUtils.isNotBlank(v)) {
            try {
                version = Integer.parseInt(v.trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("version is not a number: " + v);
            }
        }
        SandboxStore.ScriptRow s = store.findScript(name.trim(), version);
        if (s == null) {
            throw new IllegalArgumentException("Script " + name + (version == null ? "" : " version " + version) + " does not exist or was deleted");
        }
        int timeout = s.timeoutSec;
        String t = check.params.get("timeout");
        if (StringUtils.isNotBlank(t)) {
            try {
                timeout = Math.min(timeout, Integer.parseInt(t.trim()));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("timeout is not a number: " + t);
            }
        }
        return CheckScripts.scriptPlan(check, s.name, s.version, s.body, s.interpreter, timeout, guest);
    }

    private RunVm labVm(long runId, String name) {
        for (RunVm v : rlStore.runVms(runId)) {
            if (v.name.equals(name)) {
                if (StringUtils.isAnyBlank(v.labVmid, v.labNode)) {
                    throw new CloudRuntimeException("VM " + name + " has no lab VM yet");
                }
                return v;
            }
        }
        throw new CloudRuntimeException("Run " + runId + " has no VM named " + name);
    }

    /** Gives the verifier an address on the subnet of the VM it is about to check, once per subnet. Null when ready, else the failed result. */
    private CheckResult ensureAddress(GuestExec exec, VerifierId id, VerifierRef verifier, CheckSpec check) {
        String cidr = CheckScripts.verifierAddress(check.testIp, check.params.get("source"));
        if (cidr == null) {
            return null;
        }
        String network = CheckScripts.networkOf(cidr);
        String have = StringUtils.defaultString(verifier.address);
        for (String a : have.split(",")) {
            if (!a.isEmpty() && CheckScripts.networkOf(a).equals(network)) {
                return null;
            }
        }
        String text = "IF=$(ls /sys/class/net | grep -v '^lo$' | head -n1)\nip link set \"$IF\" up\nip addr add " + CheckScripts.q(cidr) + " dev \"$IF\"\n";
        Outcome o = exec.run(id.node, id.vmid, new Plan("/bin/sh", text, 20, out -> CheckResult.pass("")));
        if (o.exit != 0) {
            return CheckResult.fail("The verifier could not take address " + cidr + ": " + StringUtils.abbreviate(StringUtils.defaultIfBlank(o.err, o.out).trim(), 200));
        }
        verifier.address = have.isEmpty() ? cidr : have + "," + cidr;
        return null;
    }

    // ---------------------------------------------------------------- destroy

    @Override
    public void destroy(VerifierRef verifier) {
        if (verifier == null || StringUtils.isBlank(verifier.id)) {
            return;
        }
        VerifierId id = VerifierId.parse(verifier.id);
        TargetRef target = targets.byId(id.targetId);
        if (!deleteVerifier(vms(target), id)) {
            throw new CloudRuntimeException("The verifier VM " + id.vmid + " is still listed after the delete");
        }
    }

    boolean deleteVerifier(PveVms vms, VerifierId id) {
        return VerifierReaper.deleteVerifier(vms, targets.byId(id.targetId), id);
    }
}
