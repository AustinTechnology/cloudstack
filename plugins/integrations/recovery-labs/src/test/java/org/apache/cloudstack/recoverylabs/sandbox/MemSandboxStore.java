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

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/** An in-memory {@link SandboxStore} with the same rules as the SQL: exclusive lease, lowest free VLAN first, release and quarantine by run. */
public class MemSandboxStore implements SandboxStore {
    private final TreeMap<Integer, VlanRow> vlans = new TreeMap<>();
    private final List<ScriptRow> scripts = new ArrayList<>();
    private long seq = 0;

    private static VlanRow copy(VlanRow v) {
        VlanRow c = new VlanRow();
        c.id = v.id;
        c.uuid = v.uuid;
        c.vlan = v.vlan;
        c.state = v.state;
        c.runId = v.runId;
        c.runUuid = v.runId == null ? null : "run-" + v.runId;
        c.leased = v.leased;
        c.quarantined = v.quarantined;
        c.reason = v.reason;
        c.created = v.created;
        return c;
    }

    @Override
    public List<VlanRow> listVlans(String state, String uuid) {
        return vlans.values().stream().filter(v -> (state == null || v.state.equals(state)) && (uuid == null || v.uuid.equals(uuid))).map(MemSandboxStore::copy)
                .collect(Collectors.toList());
    }

    @Override
    public VlanRow findVlan(int vlan) {
        VlanRow v = vlans.get(vlan);
        return v == null ? null : copy(v);
    }

    @Override
    public void addVlan(int vlan, Instant now) {
        if (vlans.containsKey(vlan)) {
            throw new IllegalStateException("duplicate key (uk_rl_vlan_vlan)");
        }
        VlanRow v = new VlanRow();
        v.id = ++seq;
        v.uuid = UUID.randomUUID().toString();
        v.vlan = vlan;
        v.state = FREE;
        v.created = now;
        vlans.put(vlan, v);
    }

    @Override
    public boolean removeFreeVlan(int vlan) {
        VlanRow v = vlans.get(vlan);
        if (v == null || !FREE.equals(v.state)) {
            return false;
        }
        vlans.remove(vlan);
        return true;
    }

    @Override
    public VlanRow lease(long runId, Instant now) {
        for (VlanRow v : vlans.values()) {
            if (LEASED.equals(v.state) && v.runId == runId) {
                return copy(v);
            }
        }
        for (VlanRow v : vlans.values()) {
            if (FREE.equals(v.state)) {
                v.state = LEASED;
                v.runId = runId;
                v.leased = now;
                return copy(v);
            }
        }
        return null;
    }

    /** Runs the (pretend) run table says are DONE. */
    public final Set<Long> doneRuns = new HashSet<>();

    @Override
    public int freeStaleLeases() {
        int n = 0;
        for (VlanRow v : vlans.values()) {
            if (LEASED.equals(v.state) && v.runId != null && doneRuns.contains(v.runId)) {
                v.state = FREE;
                v.runId = null;
                v.leased = null;
                n++;
            }
        }
        return n;
    }

    @Override
    public boolean holdsLease(long runId, int vlan) {
        VlanRow v = vlans.get(vlan);
        return v != null && LEASED.equals(v.state) && v.runId != null && v.runId == runId;
    }

    @Override
    public void release(long runId, int vlan) {
        for (VlanRow v : vlans.values()) {
            if (v.runId != null && v.runId == runId && !FREE.equals(v.state) && (vlan == 0 || v.vlan == vlan)) {
                v.state = FREE;
                v.runId = null;
                v.leased = null;
                v.quarantined = null;
                v.reason = null;
            }
        }
    }

    @Override
    public void quarantine(long runId, int vlan, String reason, Instant now) {
        boolean any = false;
        for (VlanRow v : vlans.values()) {
            if (v.runId != null && v.runId == runId && !FREE.equals(v.state)) {
                v.state = QUARANTINED;
                v.quarantined = now;
                v.reason = reason;
                any = true;
            }
        }
        VlanRow v = vlans.get(vlan);
        if (!any && v != null && FREE.equals(v.state)) {
            v.state = QUARANTINED;
            v.runId = runId;
            v.quarantined = now;
            v.reason = reason;
        }
    }

    @Override
    public List<ScriptRow> listScripts(boolean allVersions, String name, String uuid) {
        List<ScriptRow> live = scripts.stream().filter(s -> s.removed == null && (name == null || s.name.equals(name)) && (uuid == null || s.uuid.equals(uuid)))
                .sorted((a, b) -> a.name.equals(b.name) ? b.version - a.version : a.name.compareTo(b.name)).collect(Collectors.toList());
        if (allVersions) {
            return live;
        }
        Set<String> seen = new HashSet<>();
        return live.stream().filter(s -> seen.add(s.name)).collect(Collectors.toList());
    }

    @Override
    public ScriptRow findScript(String name, Integer version) {
        return scripts.stream().filter(s -> s.removed == null && s.name.equals(name) && (version == null || s.version == version))
                .max((a, b) -> a.version - b.version).orElse(null);
    }

    @Override
    public ScriptRow findScriptByUuid(String uuid) {
        return scripts.stream().filter(s -> s.removed == null && s.uuid.equals(uuid)).findFirst().orElse(null);
    }

    @Override
    public int maxVersion(String name) {
        return scripts.stream().filter(s -> s.name.equals(name)).mapToInt(s -> s.version).max().orElse(0);
    }

    @Override
    public void insertScript(ScriptRow row) {
        row.id = ++seq;
        row.uuid = row.uuid == null ? UUID.randomUUID().toString() : row.uuid;
        scripts.add(row);
    }

    @Override
    public void removeScript(String name, Instant now) {
        for (ScriptRow s : scripts) {
            if (s.name.equals(name) && s.removed == null) {
                s.removed = now;
            }
        }
    }
}
