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
import java.util.Date;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.recoverylabs.core.RlAccess;
import org.apache.cloudstack.recoverylabs.sandbox.api.command.AddRecoveryLabVlansCmd;
import org.apache.cloudstack.recoverylabs.sandbox.api.command.CreateRecoveryLabScriptCmd;
import org.apache.cloudstack.recoverylabs.sandbox.api.command.DeleteRecoveryLabScriptCmd;
import org.apache.cloudstack.recoverylabs.sandbox.api.command.ListRecoveryLabScriptsCmd;
import org.apache.cloudstack.recoverylabs.sandbox.api.command.ListRecoveryLabVlansCmd;
import org.apache.cloudstack.recoverylabs.sandbox.api.command.RemoveRecoveryLabVlansCmd;
import org.apache.cloudstack.recoverylabs.sandbox.api.command.UpdateRecoveryLabScriptCmd;
import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabScriptResponse;
import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabVlanResponse;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.commons.lang3.StringUtils;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;

/**
 * The sandbox lane's commands: the lab VLAN pool and the stored verifier scripts. Admin-only except {@code listRecoveryLabScripts}, which a customer
 * may call for names and descriptions but never the body. Failures reach the caller as {@link ServerApiException}, because a plain runtime exception
 * shows as "Internal error executing command".
 */
public class SandboxManagerImpl extends ManagerBase implements SandboxService, PluggableService, Configurable {
    @Inject
    private SandboxStore store;
    @Inject
    private RlAccess access;
    @Inject
    private HistoryService history;
    @Inject
    private DomainDao domainDao;
    @Inject
    private VlanRules.NetworkFacts facts;
    private Clock clock = Clock.systemUTC();

    public SandboxManagerImpl() {
    }

    public SandboxManagerImpl(SandboxStore store, RlAccess access, HistoryService history, DomainDao domainDao, VlanRules.NetworkFacts facts, Clock clock) {
        this.store = store;
        this.access = access;
        this.history = history;
        this.domainDao = domainDao;
        this.facts = facts;
        this.clock = clock;
    }

    private static ServerApiException invalid(String message) {
        return new ServerApiException(ApiErrorCode.PARAM_ERROR, message);
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private static Date date(java.time.Instant i) {
        return i == null ? null : Date.from(i);
    }

    private void record(String type, String uuid, String event, String description) {
        history.record(type, uuid, event, description, access.callerUserId());
    }

    // ---------------------------------------------------------------- VLAN pool

    private RecoveryLabVlanResponse response(SandboxStore.VlanRow v) {
        RecoveryLabVlanResponse r = new RecoveryLabVlanResponse();
        r.setId(v.uuid);
        r.setVlan(v.vlan);
        r.setState(v.state);
        r.setRunId(v.runUuid);
        r.setVerificationJobName(v.jobName);
        if (v.domainId != null && domainDao != null) {
            Domain d = domainDao.findById(v.domainId);
            r.setDomain(d == null ? null : d.getName());
        }
        r.setLeased(date(v.leased));
        r.setQuarantined(date(v.quarantined));
        r.setReason(v.reason);
        r.setCreated(date(v.created));
        return r;
    }

    @Override
    public List<RecoveryLabVlanResponse> listVlans(String id, String state) {
        access.requireRootAdmin();
        if (state != null && !SandboxStore.FREE.equals(state) && !SandboxStore.LEASED.equals(state) && !SandboxStore.QUARANTINED.equals(state)) {
            throw invalid("state is free, leased or quarantined");
        }
        List<RecoveryLabVlanResponse> out = new ArrayList<>();
        for (SandboxStore.VlanRow v : store.listVlans(state, id)) {
            out.add(response(v));
        }
        return out;
    }

    @Override
    public List<RecoveryLabVlanResponse> addVlans(String spec) {
        access.requireRootAdmin();
        List<Integer> vlans;
        try {
            vlans = VlanRules.parse(spec);
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
        List<String> problems = new ArrayList<>(VlanRules.refusals(vlans, facts));
        for (int v : vlans) {
            if (store.findVlan(v) != null) {
                problems.add("VLAN " + v + " is already in the pool");
            }
        }
        if (!problems.isEmpty()) {
            throw refuse("No VLAN was added. " + String.join("; ", problems));
        }
        List<RecoveryLabVlanResponse> out = new ArrayList<>();
        for (int v : vlans) {
            store.addVlan(v, clock.instant());
            SandboxStore.VlanRow row = store.findVlan(v);
            record("vlan", row.uuid, "VLAN_ADDED", "Lab VLAN " + v + " added to the pool");
            out.add(response(row));
        }
        return out;
    }

    @Override
    public void removeVlans(String spec) {
        access.requireRootAdmin();
        List<Integer> vlans;
        try {
            vlans = VlanRules.parse(spec);
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
        List<String> problems = new ArrayList<>();
        for (int v : vlans) {
            SandboxStore.VlanRow row = store.findVlan(v);
            if (row == null) {
                problems.add("VLAN " + v + " is not in the pool");
            } else if (!SandboxStore.FREE.equals(row.state)) {
                problems.add("VLAN " + v + " is " + row.state + (row.state.equals(SandboxStore.QUARANTINED) ? " (release it from the Orphans page first)" : " by a run"));
            }
        }
        if (!problems.isEmpty()) {
            throw refuse("No VLAN was removed. " + String.join("; ", problems));
        }
        for (int v : vlans) {
            SandboxStore.VlanRow row = store.findVlan(v);
            if (!store.removeFreeVlan(v)) {
                throw refuse("VLAN " + v + " was taken by a run while removing: it stays in the pool");
            }
            record("vlan", row.uuid, "VLAN_REMOVED", "Lab VLAN " + v + " removed from the pool");
        }
    }

    // ---------------------------------------------------------------- scripts

    private RecoveryLabScriptResponse response(SandboxStore.ScriptRow s, boolean withBody) {
        RecoveryLabScriptResponse r = new RecoveryLabScriptResponse();
        r.setId(s.uuid);
        r.setName(s.name);
        r.setVersion(s.version);
        r.setDescription(s.description);
        r.setInterpreter(s.interpreter);
        r.setTimeoutSec(s.timeoutSec);
        r.setBodySize(s.body == null ? 0 : s.body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        if (withBody) {
            r.setBody(s.body);
        }
        r.setCreatedBy(s.createdBy);
        r.setCreated(date(s.created));
        return r;
    }

    @Override
    public List<RecoveryLabScriptResponse> listScripts(String id, String name, boolean allVersions) {
        boolean admin = access.isRootAdmin();
        if (!admin) {
            access.requireRead(access.callerDomainId());
        }
        List<RecoveryLabScriptResponse> out = new ArrayList<>();
        for (SandboxStore.ScriptRow s : store.listScripts(allVersions, StringUtils.trimToNull(name), StringUtils.trimToNull(id))) {
            out.add(response(s, admin));
        }
        return out;
    }

    private String callerName() {
        try {
            return org.apache.cloudstack.context.CallContext.current().getCallingUser().getUsername();
        } catch (RuntimeException e) {
            Long u = access.callerUserId();
            return u == null ? null : "user " + u;
        }
    }

    @Override
    public RecoveryLabScriptResponse createScript(ScriptParams p) {
        access.requireRootAdmin();
        SandboxStore.ScriptRow row;
        try {
            row = newRow(ScriptRules.name(p.name), p);
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
        if (!store.listScripts(false, row.name, null).isEmpty()) {
            throw refuse("A script named " + row.name + " exists: edit it to write a new version");
        }
        row.version = store.maxVersion(row.name) + 1;
        store.insertScript(row);
        record("script", row.uuid, "SCRIPT_CREATED", "Script " + row.name + " version " + row.version + " created");
        return response(row, true);
    }

    private SandboxStore.ScriptRow newRow(String name, ScriptParams p) {
        SandboxStore.ScriptRow row = new SandboxStore.ScriptRow();
        row.name = name;
        row.description = ScriptRules.description(p.description);
        row.interpreter = ScriptRules.interpreter(p.interpreter);
        row.timeoutSec = ScriptRules.timeout(p.timeoutSec);
        row.body = ScriptRules.body(p.body);
        row.createdBy = callerName();
        row.created = clock.instant();
        return row;
    }

    @Override
    public RecoveryLabScriptResponse updateScript(String id, ScriptParams p) {
        access.requireRootAdmin();
        SandboxStore.ScriptRow current = store.findScriptByUuid(id);
        if (current == null) {
            throw invalid("No script with id " + id);
        }
        SandboxStore.ScriptRow latest = store.findScript(current.name, null);
        ScriptParams merged = new ScriptParams();
        merged.description = p.description != null ? p.description : latest.description;
        merged.body = p.body != null ? p.body : latest.body;
        merged.interpreter = p.interpreter != null ? p.interpreter : latest.interpreter;
        merged.timeoutSec = p.timeoutSec != null ? p.timeoutSec : latest.timeoutSec;
        SandboxStore.ScriptRow row;
        try {
            row = newRow(current.name, merged);
        } catch (IllegalArgumentException e) {
            throw invalid(e.getMessage());
        }
        row.version = store.maxVersion(current.name) + 1;
        store.insertScript(row);
        record("script", row.uuid, "SCRIPT_UPDATED", "Script " + row.name + " version " + row.version + " written");
        return response(row, true);
    }

    @Override
    public void deleteScript(String id) {
        access.requireRootAdmin();
        SandboxStore.ScriptRow current = store.findScriptByUuid(id);
        if (current == null) {
            throw invalid("No script with id " + id);
        }
        store.removeScript(current.name, clock.instant());
        record("script", current.uuid, "SCRIPT_DELETED", "Script " + current.name + " deleted (every version)");
    }

    // ---------------------------------------------------------------- plug-in plumbing

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListRecoveryLabVlansCmd.class);
        cmds.add(AddRecoveryLabVlansCmd.class);
        cmds.add(RemoveRecoveryLabVlansCmd.class);
        cmds.add(ListRecoveryLabScriptsCmd.class);
        cmds.add(CreateRecoveryLabScriptCmd.class);
        cmds.add(UpdateRecoveryLabScriptCmd.class);
        cmds.add(DeleteRecoveryLabScriptCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return SandboxService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return SandboxConfig.all();
    }
}
