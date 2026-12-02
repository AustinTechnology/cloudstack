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

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.sandbox.CheckScripts.Outcome;
import org.apache.cloudstack.recoverylabs.sandbox.CheckScripts.Plan;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Runs a {@link Plan} in a guest through the QEMU guest agent only: {@code agent/exec} with the script on stdin, then {@code agent/exec-status} until
 * the process exits or the deadline passes. The Proxmox exec call takes one {@code command}, so the interpreter is that command and the text is
 * its stdin. Output is capped at 64 KiB. Needs {@code VM.GuestAgent.Unrestricted} on the lab pool.
 */
public class GuestExec {
    /** Extra seconds past the plan's own timeout before the poll gives up (the script's {@code timeout} fires first). */
    private static final int GRACE_SEC = 15;

    private final PveVms vms;

    public GuestExec(PveVms vms) {
        this.vms = vms;
    }

    /** True when the agent answers a ping within the time. */
    public boolean agentAnswers(String node, String vmid, int waitSec) {
        long deadline = vms.clock().millis() + waitSec * 1000L;
        while (true) {
            try {
                vms.api().post(PveVms.vmPath(node, vmid, "agent/ping"), new LinkedHashMap<>());
                return true;
            } catch (CloudRuntimeException e) {
                // the agent is not up yet
            }
            if (vms.clock().millis() >= deadline) {
                return false;
            }
            vms.sleeper().sleep(3000);
        }
    }

    public Outcome run(String node, String vmid, Plan plan) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("command", plan.interpreter);
        form.put("input-data", plan.stdin);
        JsonNode started = vms.api().post(PveVms.vmPath(node, vmid, "agent/exec"), form);
        int pid = started.path("pid").asInt(-1);
        if (pid < 0) {
            throw new CloudRuntimeException("The guest agent did not start the command on VM " + vmid);
        }
        long deadline = vms.clock().millis() + (plan.timeoutSec + GRACE_SEC) * 1000L;
        Map<String, String> q = new LinkedHashMap<>();
        q.put("pid", String.valueOf(pid));
        while (true) {
            JsonNode s = vms.api().get(PveVms.vmPath(node, vmid, "agent/exec-status"), q);
            if (s.path("exited").asInt(0) == 1) {
                int exit = s.has("exitcode") ? s.get("exitcode").asInt() : (s.has("signal") ? 128 + s.get("signal").asInt() : 0);
                return new Outcome(exit, CheckScripts.cap(s.path("out-data").asText("")), CheckScripts.cap(s.path("err-data").asText("")), false);
            }
            if (vms.clock().millis() >= deadline) {
                return new Outcome(124, "", "", true);
            }
            vms.sleeper().sleep(1000);
        }
    }
}
