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
import java.util.LinkedHashMap;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.spi.LabNetwork;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The lab VLAN pool and the isolation proof (DESIGN 6.1). One run holds one VLAN exclusively; {@code attach} puts every NIC of the powered-off VM on
 * the lab bridge and tag; {@code verifyIsolated} re-reads {@code config?current=1} and refuses unless every NIC carries the lab tag. A VLAN whose
 * teardown failed is quarantined, never reused, until an admin releases it. This lane never edits a VM outside the lab VMID range.
 */
public class LabNetworkImpl implements LabNetwork {
    private static final Logger LOG = LogManager.getLogger(LabNetworkImpl.class);

    @Inject
    private SandboxStore store;
    @Inject
    private TargetResolver targets;
    @Inject
    private PveApiFactory pve;
    private Clock clock = Clock.systemUTC();
    private PveVms.Sleeper sleeper = PveVms.REAL_SLEEPER;

    public LabNetworkImpl() {
    }

    public LabNetworkImpl(SandboxStore store, TargetResolver targets, PveApiFactory pve, Clock clock, PveVms.Sleeper sleeper) {
        this.store = store;
        this.targets = targets;
        this.pve = pve;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    @Override
    public VlanLease lease(RunRef run) {
        int stale = store.freeStaleLeases();
        if (stale > 0) {
            LOG.warn("Freed {} lab VLAN(s) still leased to a finished run", stale);
        }
        SandboxStore.VlanRow row = store.lease(run.id, clock.instant());
        if (row == null) {
            throw new CloudRuntimeException("No lab VLAN is free: every VLAN of the pool is leased or quarantined. Add VLANs on the Sandbox page or release a quarantined one");
        }
        LOG.info("Run {} leased lab VLAN {}", run.id, row.vlan);
        return new VlanLease(row.vlan, run.id);
    }

    @Override
    public void attach(LabVmRef vm, VlanLease lease) {
        requireLeaseHeld(lease);
        TargetRef target = targets.targetOfRun(lease.runId);
        String bridge = bridgeOf(target);
        PveVms.requireLabVmid(target, vm.vmid);
        PveVms vms = new PveVms(pve.open(target), sleeper, clock);
        String status = vms.status(vm.node, vm.vmid);
        if (!"stopped".equals(status)) {
            throw new CloudRuntimeException("VM " + vm.vmid + " is " + status + ": the NIC tag is set only while it is powered off");
        }
        JsonNode cfg = vms.config(vm.node, vm.vmid);
        Map<String, String> nics = NicRules.nics(cfg);
        if (nics.isEmpty()) {
            LOG.info("Lab VM {} has no NIC; nothing to tag", vm.vmid);
            return;
        }
        Map<String, String> form = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : nics.entrySet()) {
            form.put(e.getKey(), NicRules.retag(e.getValue(), bridge, lease.vlan));
        }
        vms.api().put(PveVms.vmPath(vm.node, vm.vmid, "config"), form);
        LOG.info("Lab VM {} on {}: {} NIC(s) set to bridge {} tag {}", vm.vmid, vm.node, nics.size(), bridge, lease.vlan);
    }

    @Override
    public void verifyIsolated(LabVmRef vm, VlanLease lease) {
        requireLeaseHeld(lease);
        TargetRef target = targets.targetOfRun(lease.runId);
        String bridge = bridgeOf(target);
        PveVms.requireLabVmid(target, vm.vmid);
        PveVms vms = new PveVms(pve.open(target), sleeper, clock);
        JsonNode cfg = vms.config(vm.node, vm.vmid);
        String problem = NicRules.firstProblem(cfg, bridge, lease.vlan);
        if (problem != null) {
            throw new CloudRuntimeException("VM " + vm.vmid + " is not isolated on lab VLAN " + lease.vlan + ": " + problem);
        }
    }

    @Override
    public void release(VlanLease lease) {
        store.release(lease.runId, lease.vlan);
        LOG.info("Run {} released lab VLAN {}", lease.runId, lease.vlan);
    }

    @Override
    public void quarantine(VlanLease lease, String reason) {
        store.quarantine(lease.runId, lease.vlan, StringUtils.abbreviate(reason, 500), clock.instant());
        LOG.warn("Lab VLAN {} of run {} is quarantined: {}", lease.vlan, lease.runId, reason);
    }

    private void requireLeaseHeld(VlanLease lease) {
        if (lease.vlan <= 0 || !store.holdsLease(lease.runId, lease.vlan)) {
            throw new CloudRuntimeException("Run " + lease.runId + " does not hold lab VLAN " + lease.vlan);
        }
    }

    static String bridgeOf(TargetRef target) {
        String bridge = target.config.get(TargetConfig.BRIDGE);
        if (StringUtils.isBlank(bridge)) {
            throw new CloudRuntimeException("Target " + target.name + " has no lab bridge (" + TargetConfig.BRIDGE + ")");
        }
        return bridge.trim();
    }
}
