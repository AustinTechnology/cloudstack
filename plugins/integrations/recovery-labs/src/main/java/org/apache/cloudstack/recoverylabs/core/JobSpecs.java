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
package org.apache.cloudstack.recoverylabs.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.recoverylabs.core.RlModel.JobVm;
import org.apache.cloudstack.recoverylabs.spi.RlValues.CheckSpec;
import org.apache.cloudstack.recoverylabs.spi.RlValues.FileSpec;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Parses and validates the JSON a job VM carries: {@code checks}, {@code evidence} and {@code hw_profile} (DESIGN 3.4, 6.3, 7.3). */
public final class JobSpecs {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    public static final Set<String> CHECK_TYPES = new HashSet<>(Arrays.asList("heartbeat", "ping", "tcp", "http", "dns", "ldap", "script"));
    private static final Set<String> FIRMWARE = new HashSet<>(Arrays.asList("bios", "uefi"));
    private static final Set<String> DISK_BUS = new HashSet<>(Arrays.asList("virtio", "scsi", "sata"));
    private static final Set<String> NIC_MODEL = new HashSet<>(Arrays.asList("virtio", "e1000"));

    private JobSpecs() {
    }

    private static JsonNode tree(String json, String what) {
        try {
            return MAPPER.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(what + " is not valid JSON: " + e.getOriginalMessage());
        } catch (IOException e) {
            throw new IllegalArgumentException(what + " is not valid JSON");
        }
    }

    /** The checks of a VM. An empty list means the default: heartbeat, or ping for a VM marked "no agent". */
    public static List<CheckSpec> checks(JobVm vm) {
        List<CheckSpec> out = new ArrayList<>();
        if (StringUtils.isNotBlank(vm.checks)) {
            JsonNode n = tree(vm.checks, "checks");
            if (!n.isArray()) {
                throw new IllegalArgumentException("checks must be a JSON array");
            }
            for (JsonNode c : n) {
                String type = c.path("type").asText("").toLowerCase();
                if (!CHECK_TYPES.contains(type)) {
                    throw new IllegalArgumentException("Unknown check type '" + type + "' on " + vm.name + " (use " + CHECK_TYPES + ")");
                }
                CheckSpec s = new CheckSpec();
                s.type = type;
                s.required = c.path("required").asBoolean(true);
                s.where = c.path("where").asText("verifier");
                s.timeoutSec = c.path("timeout").asInt(60);
                s.testIp = vm.testIp;
                s.vmName = vm.name;
                JsonNode p = c.path("params");
                for (Iterator<Map.Entry<String, JsonNode>> it = p.fields(); it.hasNext();) {
                    Map.Entry<String, JsonNode> e = it.next();
                    s.params.put(e.getKey(), e.getValue().asText());
                }
                if (("tcp".equals(type)) && !s.params.containsKey("port")) {
                    throw new IllegalArgumentException("A tcp check on " + vm.name + " needs params.port");
                }
                out.add(s);
            }
        }
        if (out.isEmpty()) {
            CheckSpec s = new CheckSpec();
            s.type = vm.noAgent ? "ping" : "heartbeat";
            s.testIp = vm.testIp;
            s.vmName = vm.name;
            out.add(s);
        }
        return out;
    }

    public static boolean wantsScreenshot(JobVm vm) {
        if (StringUtils.isBlank(vm.evidence)) {
            return true;
        }
        return tree(vm.evidence, "evidence").path("screenshot").asBoolean(true);
    }

    public static List<FileSpec> files(JobVm vm) {
        List<FileSpec> out = new ArrayList<>();
        if (StringUtils.isBlank(vm.evidence)) {
            return out;
        }
        for (JsonNode f : tree(vm.evidence, "evidence").path("files")) {
            FileSpec s = new FileSpec();
            s.path = f.path("path").asText("");
            if (s.path.isEmpty()) {
                throw new IllegalArgumentException("An evidence file on " + vm.name + " has no path");
            }
            s.volumeHint = f.has("volume_hint") ? f.get("volume_hint").asText() : null;
            s.keepContent = f.path("keep_content").asBoolean(false);
            JsonNode e = f.path("expect");
            s.minSize = e.has("min_size") ? e.get("min_size").asLong() : null;
            s.sha256 = e.has("sha256") ? e.get("sha256").asText().toLowerCase() : null;
            s.regex = e.has("regex") ? e.get("regex").asText() : null;
            out.add(s);
        }
        return out;
    }

    public static Map<String, String> hwProfile(JobVm vm) {
        Map<String, String> m = new HashMap<>();
        if (StringUtils.isBlank(vm.hwProfile)) {
            return m;
        }
        JsonNode n = tree(vm.hwProfile, "hw_profile");
        for (Iterator<Map.Entry<String, JsonNode>> it = n.fields(); it.hasNext();) {
            Map.Entry<String, JsonNode> e = it.next();
            m.put(e.getKey(), e.getValue().asText());
        }
        return m;
    }

    /** Throws IllegalArgumentException with a message the admin can act on. Called when a job is created or updated. */
    public static void validate(JobVm vm) {
        if (StringUtils.isBlank(vm.name)) {
            throw new IllegalArgumentException("Every VM needs a name");
        }
        if (StringUtils.isBlank(vm.backupObjectRef)) {
            throw new IllegalArgumentException("VM " + vm.name + " needs backupobjectref");
        }
        if (vm.bootGroup < 1) {
            throw new IllegalArgumentException("VM " + vm.name + ": bootgroup starts at 1");
        }
        checks(vm);
        files(vm);
        Map<String, String> hw = hwProfile(vm);
        if (hw.containsKey("firmware") && !FIRMWARE.contains(hw.get("firmware"))) {
            throw new IllegalArgumentException("VM " + vm.name + ": firmware must be bios or uefi");
        }
        if (hw.containsKey("disk_bus") && !DISK_BUS.contains(hw.get("disk_bus"))) {
            throw new IllegalArgumentException("VM " + vm.name + ": disk_bus must be virtio, scsi or sata");
        }
        if (hw.containsKey("nic_model") && !NIC_MODEL.contains(hw.get("nic_model"))) {
            throw new IllegalArgumentException("VM " + vm.name + ": nic_model must be virtio or e1000");
        }
    }

    /** Parses the {@code vms} parameter of createRecoveryLabJob: a JSON array of VM objects. */
    public static List<JobVm> parseVms(String json) {
        JsonNode n = tree(json, "vms");
        if (!n.isArray() || n.size() == 0) {
            throw new IllegalArgumentException("vms must be a non-empty JSON array");
        }
        List<JobVm> out = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (JsonNode v : n) {
            JobVm vm = new JobVm();
            vm.name = v.path("name").asText("");
            vm.backupObjectRef = v.path("backupobjectref").asText("");
            vm.bootGroup = v.path("bootgroup").asInt(1);
            vm.dependsOn = v.has("dependson") ? v.get("dependson").asText() : null;
            vm.required = v.path("required").asBoolean(true);
            vm.noAgent = v.path("noagent").asBoolean(false);
            vm.testIp = v.has("testip") ? v.get("testip").asText() : null;
            vm.bootTimeoutMin = v.has("boottimeout") ? v.get("boottimeout").asInt() : null;
            vm.hwProfile = v.has("hwprofile") ? v.get("hwprofile").toString() : null;
            vm.checks = v.has("checks") ? v.get("checks").toString() : null;
            vm.evidence = v.has("evidence") ? v.get("evidence").toString() : null;
            validate(vm);
            if (!names.add(vm.name.toLowerCase())) {
                throw new IllegalArgumentException("Two VMs are named " + vm.name);
            }
            out.add(vm);
        }
        return out;
    }
}
