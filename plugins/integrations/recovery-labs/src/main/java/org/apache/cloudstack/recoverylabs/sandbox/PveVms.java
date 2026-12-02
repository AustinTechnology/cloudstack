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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/** The Proxmox VM operations the lane needs, over a {@link PveApi}: look up, wait for a task, power, delete and read the delete back. */
public class PveVms {
    /** Waits between polls; the tests replace it with a step of a fake clock. */
    public interface Sleeper {
        void sleep(long millis);
    }

    public static final Sleeper REAL_SLEEPER = millis -> {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CloudRuntimeException("Interrupted while waiting for Proxmox");
        }
    };

    /** A VM as {@code /cluster/resources} lists it. */
    public static final class VmInfo {
        public final String node;
        public final int vmid;
        public final String name;
        public final String status;
        public final boolean template;

        VmInfo(String node, int vmid, String name, String status, boolean template) {
            this.node = node;
            this.vmid = vmid;
            this.name = name;
            this.status = status;
            this.template = template;
        }
    }

    private final PveApi api;
    private final Sleeper sleeper;
    private final Clock clock;

    public PveVms(PveApi api, Sleeper sleeper, Clock clock) {
        this.api = api;
        this.sleeper = sleeper;
        this.clock = clock;
    }

    public PveApi api() {
        return api;
    }

    public Sleeper sleeper() {
        return sleeper;
    }

    public Clock clock() {
        return clock;
    }

    static String vmPath(String node, String vmid, String tail) {
        return "/nodes/" + node + "/qemu/" + vmid + (tail == null || tail.isEmpty() ? "" : "/" + tail);
    }

    public Map<Integer, VmInfo> vms() {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("type", "vm");
        JsonNode list = api.get("/cluster/resources", q);
        Map<Integer, VmInfo> out = new LinkedHashMap<>();
        if (list != null && list.isArray()) {
            for (JsonNode n : list) {
                if (!"qemu".equals(n.path("type").asText("qemu")) || !n.has("vmid")) {
                    continue;
                }
                int id = n.get("vmid").asInt();
                out.put(id, new VmInfo(n.path("node").asText(""), id, n.path("name").asText(""), n.path("status").asText(""), n.path("template").asInt(0) == 1));
            }
        }
        return out;
    }

    public VmInfo find(String vmid) {
        return vms().get(Integer.parseInt(vmid));
    }

    public JsonNode config(String node, String vmid) {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("current", "1");
        return api.get(vmPath(node, vmid, "config"), q);
    }

    public String status(String node, String vmid) {
        return api.get(vmPath(node, vmid, "status/current"), null).path("status").asText("");
    }

    /** Waits for a Proxmox task; throws when it ends with anything but OK or does not end in time. */
    public void waitTask(String node, String upid, int timeoutSec, String what) {
        if (upid == null || upid.isEmpty()) {
            return;
        }
        long deadline = clock.millis() + timeoutSec * 1000L;
        while (true) {
            JsonNode s = api.get("/nodes/" + node + "/tasks/" + upid + "/status", null);
            if ("stopped".equals(s.path("status").asText())) {
                String exit = s.path("exitstatus").asText("");
                if (!"OK".equals(exit) && !exit.startsWith("WARNINGS")) {
                    throw new CloudRuntimeException(what + " failed on " + node + ": " + exit);
                }
                return;
            }
            if (clock.millis() >= deadline) {
                throw new CloudRuntimeException(what + " did not finish on " + node + " within " + timeoutSec + " s");
            }
            sleeper.sleep(2000);
        }
    }

    /** The task id a start, stop, clone or delete returns, or an empty string when the reply has none. */
    public static String upid(JsonNode data) {
        return data == null || data.isNull() || data.isObject() ? "" : data.asText("");
    }

    /**
     * Stops (hard) and deletes the VM with its disks, then reads the delete back from {@code /cluster/resources}. "Already gone" is success.
     * @return true only when the VM is no longer listed
     */
    public boolean deleteVm(String node, String vmid) {
        VmInfo info = find(vmid);
        if (info == null) {
            return true;
        }
        String n = StringUtils.defaultIfBlank(info.node, node);
        if ("running".equals(info.status) || "paused".equals(info.status)) {
            waitTask(n, upid(api.post(vmPath(n, vmid, "status/stop"), new LinkedHashMap<>())), 120, "Stopping VM " + vmid);
        }
        Map<String, String> q = new LinkedHashMap<>();
        // no purge and no skiplock: both need rights the lab token does not have, and a lab VM is in no backup job, replication job or HA group
        q.put("destroy-unreferenced-disks", "1");
        waitTask(n, upid(api.delete(vmPath(n, vmid, null), q)), 300, "Deleting VM " + vmid);
        return find(vmid) == null;
    }

    /** The free VMIDs of the target's range, highest first: the verifier takes ids from the top so it rarely races a restore for the same id. */
    public List<Integer> freeIdsFromTop(TargetRef target) {
        int min = intConfig(target, TargetConfig.VMID_MIN, 990000);
        int max = intConfig(target, TargetConfig.VMID_MAX, 990999);
        Set<Integer> used = new HashSet<>(vms().keySet());
        List<Integer> out = new ArrayList<>();
        for (int id = max; id >= min; id--) {
            if (!used.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    public static int intConfig(TargetRef target, String key, int dflt) {
        String v = target.config.get(key);
        if (StringUtils.isBlank(v)) {
            return dflt;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new CloudRuntimeException("Target " + target.name + ": " + key + " is not a number: " + v);
        }
    }

    /** Refuses a VMID outside the lab range: this lane never edits or deletes a VM it did not create. */
    public static void requireLabVmid(TargetRef target, String vmid) {
        int min = intConfig(target, TargetConfig.VMID_MIN, 990000);
        int max = intConfig(target, TargetConfig.VMID_MAX, 990999);
        int id;
        try {
            id = Integer.parseInt(vmid);
        } catch (NumberFormatException e) {
            throw new CloudRuntimeException("'" + vmid + "' is not a Proxmox VMID");
        }
        if (id < min || id > max) {
            throw new CloudRuntimeException("Refusing VM " + id + ": it is outside the lab VMID range " + min + "-" + max + " of target " + target.name);
        }
    }
}
