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
package org.apache.cloudstack.storage.sharedfs.smb.identity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSVO;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.AgentPayload;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAccess;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesConfig;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel.GuestAgentException;
import org.apache.cloudstack.storage.sharedfs.smb.core.HistoryStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.JobStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.JoinRequest;
import org.apache.cloudstack.storage.sharedfs.smb.core.Redact;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerJobResponse;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.JoinFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.LeaveFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.TestFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.response.DirectoryCheckResponse;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.response.DirectoryTestResponse;
import org.apache.commons.lang3.StringUtils;

import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The manager of the identity lane (DESIGN 6). Join and leave are file server jobs started in the background: the command validates,
 * writes the transient credential into the job (core encrypts it, writes it to a tmpfs file in the guest, deletes it and wipes the row when
 * the job ends), and returns the job. The preflight runs first inside the join job and stops it on any failed check. The test command runs the
 * same preflight and waits for it.
 */
public class DirectoryServiceImpl extends ManagerBase implements DirectoryService, PluggableService {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** How long the sync command waits for the background job to start (it queues behind another job of the same server). */
    long startWaitSeconds = 20;

    @Inject
    private SharedFSDao sharedFSDao;
    @Inject
    private AccountManager accountMgr;
    @Inject
    private FileServerStore servers;
    @Inject
    private JobStore jobs;
    @Inject
    private HistoryStore history;
    @Inject
    private FileSharesAccess access;
    @Inject
    private FileServerAgent agent;
    @Inject
    private DirectoryStore directory;
    @Inject
    private DirectoryAgentCommands commands;

    ExecutorService worker;

    /** A file server with its shared filesystem. */
    static final class Ctx {
        final FileServer server;
        final SharedFSVO fs;

        Ctx(FileServer server, SharedFSVO fs) {
            this.server = server;
            this.fs = fs;
        }
    }

    /** The preflight stopped a join: nothing in the directory or on the server changed. */
    private static final class PreflightStop extends GuestAgentException {
        PreflightStop(String message) {
            super(message);
        }
    }

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        worker = Executors.newFixedThreadPool(2, new NamedThreadFactory("FileShares-Identity"));
        return true;
    }

    @Override
    public boolean stop() {
        if (worker != null) {
            worker.shutdownNow();
        }
        return true;
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(JoinFileServerDomainCmd.class);
        cmds.add(LeaveFileServerDomainCmd.class);
        cmds.add(TestFileServerDomainCmd.class);
        return cmds;
    }

    // ---------------------------------------------------------------- helpers

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private static ServerApiException badParameter(IllegalArgumentException e) {
        return new ServerApiException(ApiErrorCode.PARAM_ERROR, e.getMessage());
    }

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    /** The file server of a shared filesystem the caller may manage and that is running; refuses anything else. */
    private Ctx manageable(Long sharedFsId) {
        SharedFSVO fs = sharedFsId == null ? null : sharedFSDao.findById(sharedFsId);
        FileServer s = fs == null ? null : servers.findBySharedFs(fs.getId());
        if (s == null) {
            throw refuse("File server not found");
        }
        accountMgr.checkAccess(caller(), null, false, fs);
        access.requireManage(caller(), fs.getDomainId());
        if (fs.getState() != SharedFS.State.Ready || fs.getVmId() == null) {
            throw refuse("The file server must be running to change its directory settings (state " + fs.getState() + ")");
        }
        return new Ctx(s, fs);
    }

    private static List<String> controllers(FileServer s) {
        try {
            return DirectoryRules.controllers(FileSharesConfig.parseList(s.dnsServers));
        } catch (IllegalArgumentException e) {
            throw badParameter(e);
        }
    }

    private static void requireNotJoining(FileServer s) {
        if ("joining".equals(s.directoryState)) {
            throw refuse("A join is already in progress on this file server");
        }
    }

    private static String json(Map<String, Object> m) {
        try {
            return MAPPER.writeValueAsString(m);
        } catch (JsonProcessingException e) {
            throw new CloudRuntimeException("Cannot render the request", e);
        }
    }

    /** Message text with the secret, if it appears, and any secret-shaped value removed. */
    static String scrub(String message, String secret) {
        String m = StringUtils.defaultString(message);
        if (secret != null && secret.length() >= 4) {
            m = m.replace(secret, "***");
        }
        return Redact.text(m);
    }

    private FileServerJobResponse jobResponse(Ctx c, String kind, String uuid) {
        FileServerJobResponse r = new FileServerJobResponse();
        r.setId(uuid);
        r.setFileServerId(c.fs.getUuid());
        r.setKind(kind);
        r.setState(uuid == null ? "Queued" : JobStore.RUNNING);
        r.setCreated(date(Instant.now()));
        return r;
    }

    private String awaitStart(CompletableFuture<String> started) {
        try {
            return started.get(startWaitSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- preflight

    private PreflightResult preflight(long vmId, FileServer s, String realm, List<String> dcs, boolean joined) throws GuestAgentException {
        String out = agent.execute(vmId, commands.preflight(realm, dcs, joined));
        try {
            return PreflightResult.parse(out, realm, s.staticIp);
        } catch (IllegalStateException e) {
            throw new GuestAgentException(e.getMessage());
        }
    }

    private static String resultJson(PreflightResult r) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (PreflightResult.Check c : r.checks) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", c.name);
            m.put("target", c.target);
            m.put("ok", c.ok);
            m.put("detail", c.detail);
            m.put("fix", c.fix);
            list.add(m);
        }
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("passed", r.passed());
        doc.put("checks", list);
        return json(doc);
    }

    // ---------------------------------------------------------------- join

    @Override
    public FileServerJobResponse join(JoinFileServerDomainCmd cmd) {
        final JoinRequest req = new JoinRequest();
        final String password;
        try {
            req.realm = DirectoryRules.realm(cmd.getRealm());
            req.username = DirectoryRules.username(cmd.getUsername());
            password = DirectoryRules.password(cmd.getPassword());
            req.ou = DirectoryRules.ou(cmd.getOu());
            req.adminGroup = DirectoryRules.adminGroup(cmd.getAdminGroup());
        } catch (IllegalArgumentException e) {
            throw badParameter(e);
        }
        final Ctx c = manageable(cmd.getId());
        requireNotJoining(c.server);
        final List<String> dcs = controllers(c.server);
        final Long userId = callerUserId();
        final String previousState = c.server.directoryState;
        final FileServer before = c.server;

        servers.updateDirectory(before.id, "joining", req.realm, before.netbiosDomain, req.ou, before.fqdn);
        history.record(before.id, null, "DIRECTORY.JOIN", "Join of " + req.realm + " as " + req.username + " requested", userId);

        final CompletableFuture<String> started = new CompletableFuture<>();
        try {
            worker.submit(new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    runJoin(c, req, password, dcs, previousState, userId, started);
                }
            });
        } catch (RejectedExecutionException e) {
            restore(before, previousState);
            throw refuse("The directory worker is not available; try again");
        }
        return jobResponse(c, "directory.join", awaitStart(started));
    }

    /** The background half of a join. */
    void runJoin(Ctx c, JoinRequest req, String password, List<String> dcs, String previousState, Long userId, CompletableFuture<String> started) {
        final FileServer s = c.server;
        final AtomicReference<Boolean> stoppedByPreflight = new AtomicReference<>(false);
        try {
            String result = agent.run(s.id, "directory.join", json(requestOf(req, dcs)), userId, password, job -> {
                started.complete(job.uuid);
                try {
                    return joinBody(c, req, dcs, job, stoppedByPreflight);
                } catch (PreflightStop e) {
                    throw e;
                } catch (GuestAgentException e) {
                    throw new GuestAgentException(scrub(e.getMessage(), password), e);
                } catch (RuntimeException e) {
                    throw new CloudRuntimeException(scrub(e.getMessage(), password));
                }
            });
            history.record(s.id, null, "DIRECTORY.JOIN.DONE", "Joined " + req.realm + ": " + StringUtils.abbreviate(result, 300), userId);
        } catch (RuntimeException e) {
            String reason = scrub(e.getMessage(), password);
            if (stoppedByPreflight.get()) {
                restore(s, previousState);
            } else {
                servers.updateDirectory(s.id, "failed", req.realm, s.netbiosDomain, req.ou, s.fqdn);
            }
            history.record(s.id, null, "DIRECTORY.JOIN.FAILED", reason, userId);
        } finally {
            started.complete(null);
        }
    }

    private String joinBody(Ctx c, JoinRequest req, List<String> dcs, JobStore.Job job, AtomicReference<Boolean> stoppedByPreflight) throws GuestAgentException {
        final long vm = c.fs.getVmId();
        final FileServer s = c.server;
        agent.waitForGuestAgent(vm);

        PreflightResult pre = preflight(vm, s, req.realm, dcs, false);
        directory.saveTest(s.id, resultJson(pre));
        if (!pre.passed()) {
            stoppedByPreflight.set(true);
            throw new PreflightStop("Preflight failed, nothing was changed: " + pre.summary());
        }

        String secret = jobs.secretOf(job.id);
        if (secret == null) {
            throw new GuestAgentException("The join password is no longer available; start the join again");
        }
        FileServerFlavor flavor = agent.requireFlavor(s);
        String out = agent.executeWithSecretFile(vm, flavor.join(s, req), DirectoryAgentCommands.JOIN_SECRET, secret);

        JsonNode o = parseObject(out);
        String netbios = textOrNull(o, "netbiosDomain");
        String fqdn = StringUtils.defaultIfBlank(textOrNull(o, "fqdn"), s.hostname.toLowerCase() + "." + req.realm);
        servers.updateDirectory(s.id, "joined", req.realm, netbios, req.ou, fqdn);
        directory.setAdminGroup(s.id, req.adminGroup);

        // The join is done; applying the new directory section is best effort, the next apply or poll repeats it.
        try {
            agent.converge(servers.findById(s.id), vm, flavor);
        } catch (GuestAgentException | RuntimeException e) {
            history.record(s.id, null, "DIRECTORY.JOIN.APPLY.FAILED", "Joined, but the settings could not be applied yet: " + e.getMessage(), job.userId);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("state", "joined");
        res.put("realm", req.realm);
        res.put("netbiosDomain", netbios);
        res.put("fqdn", fqdn);
        return json(res);
    }

    private static Map<String, Object> requestOf(JoinRequest req, List<String> dcs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("realm", req.realm);
        m.put("ou", req.ou);
        m.put("username", req.username);
        m.put("adminGroup", req.adminGroup);
        m.put("dcs", dcs);
        return m;
    }

    private void restore(FileServer s, String previousState) {
        servers.updateDirectory(s.id, previousState, s.realm, s.netbiosDomain, s.ou, s.fqdn);
    }

    // ---------------------------------------------------------------- leave

    @Override
    public FileServerJobResponse leave(LeaveFileServerDomainCmd cmd) {
        final String username;
        final String password;
        try {
            boolean any = StringUtils.isNotBlank(cmd.getUsername()) || StringUtils.isNotEmpty(cmd.getPassword());
            username = any ? DirectoryRules.username(cmd.getUsername()) : null;
            password = any ? DirectoryRules.password(cmd.getPassword()) : null;
        } catch (IllegalArgumentException e) {
            throw badParameter(e);
        }
        final Ctx c = manageable(cmd.getId());
        requireNotJoining(c.server);
        if ("not_joined".equals(c.server.directoryState) && StringUtils.isBlank(c.server.realm)) {
            throw refuse("This file server is not joined to a domain");
        }
        final Long userId = callerUserId();
        history.record(c.server.id, null, "DIRECTORY.LEAVE", "Leave of " + c.server.realm + " requested "
                + (username == null ? "without credentials (the computer object stays in the directory)" : "as " + username), userId);

        final CompletableFuture<String> started = new CompletableFuture<>();
        try {
            worker.submit(new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    runLeave(c, username, password, userId, started);
                }
            });
        } catch (RejectedExecutionException e) {
            throw refuse("The directory worker is not available; try again");
        }
        return jobResponse(c, "directory.leave", awaitStart(started));
    }

    void runLeave(Ctx c, String username, String password, Long userId, CompletableFuture<String> started) {
        final FileServer s = c.server;
        final String realm = s.realm;
        try {
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("realm", realm);
            request.put("username", username);
            String result = agent.run(s.id, "directory.leave", json(request), userId, password, job -> {
                started.complete(job.uuid);
                try {
                    return leaveBody(c, username, job);
                } catch (GuestAgentException e) {
                    throw new GuestAgentException(scrub(e.getMessage(), password), e);
                } catch (RuntimeException e) {
                    throw new CloudRuntimeException(scrub(e.getMessage(), password));
                }
            });
            history.record(s.id, null, "DIRECTORY.LEAVE.DONE", "Left " + realm + ": " + StringUtils.abbreviate(result, 300), userId);
        } catch (RuntimeException e) {
            history.record(s.id, null, "DIRECTORY.LEAVE.FAILED", scrub(e.getMessage(), password), userId);
        } finally {
            started.complete(null);
        }
    }

    private String leaveBody(Ctx c, String username, JobStore.Job job) throws GuestAgentException {
        final long vm = c.fs.getVmId();
        final FileServer s = c.server;
        agent.waitForGuestAgent(vm);
        AgentPayload payload = commands.leave(s.realm, username);
        String out;
        if (username == null) {
            out = agent.execute(vm, payload);
        } else {
            String secret = jobs.secretOf(job.id);
            if (secret == null) {
                throw new GuestAgentException("The password is no longer available; start the leave again");
            }
            out = agent.executeWithSecretFile(vm, payload, DirectoryAgentCommands.LEAVE_SECRET, secret);
        }
        JsonNode o = parseObject(out);
        boolean removed = o.path("computerObjectRemoved").asBoolean(false);
        String warning = textOrNull(o, "warning");

        servers.updateDirectory(s.id, "not_joined", null, null, null, null);
        directory.clear(s.id);
        try {
            agent.converge(servers.findById(s.id), vm, agent.requireFlavor(s));
        } catch (GuestAgentException | RuntimeException e) {
            history.record(s.id, null, "DIRECTORY.LEAVE.APPLY.FAILED", "Left, but the settings could not be applied yet: " + e.getMessage(), job.userId);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("state", "not_joined");
        res.put("computerObjectRemoved", removed);
        if (!removed) {
            res.put("note", "The computer object " + s.hostname + " is still in your directory; delete it there");
        }
        if (warning != null) {
            res.put("warning", warning);
        }
        return json(res);
    }

    // ---------------------------------------------------------------- test

    @Override
    public DirectoryTestResponse test(TestFileServerDomainCmd cmd) {
        final Ctx c = manageable(cmd.getId());
        requireNotJoining(c.server);
        final FileServer s = c.server;
        final List<String> dcs = controllers(s);
        final String realm;
        try {
            realm = StringUtils.isBlank(cmd.getRealm()) && StringUtils.isNotBlank(s.realm) ? s.realm : DirectoryRules.realm(cmd.getRealm());
        } catch (IllegalArgumentException e) {
            throw badParameter(e);
        }
        final boolean joined = "joined".equals(s.directoryState) || "degraded".equals(s.directoryState) || "unreachable".equals(s.directoryState);
        final AtomicReference<PreflightResult> seen = new AtomicReference<>();
        final Long userId = callerUserId();
        try {
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("realm", realm);
            request.put("dcs", dcs);
            request.put("joined", joined);
            agent.run(s.id, "directory.test", json(request), userId, null, job -> {
                agent.waitForGuestAgent(c.fs.getVmId());
                PreflightResult r = preflight(c.fs.getVmId(), s, realm, dcs, joined);
                seen.set(r);
                directory.saveTest(s.id, resultJson(r));
                return resultJson(r);
            });
        } catch (RuntimeException e) {
            history.record(s.id, null, "DIRECTORY.TEST.FAILED", "The directory test could not run: " + e.getMessage(), userId);
            throw new ServerApiException(ApiErrorCode.INTERNAL_ERROR, "The directory test could not run: " + e.getMessage());
        }
        PreflightResult r = seen.get();
        String state = s.directoryState;
        if (joined) {
            String implied = r.stateForJoined(dcs);
            if (implied != null && !implied.equals(state)) {
                servers.updateDirectory(s.id, implied, s.realm, s.netbiosDomain, s.ou, s.fqdn);
                state = implied;
            }
        }
        history.record(s.id, null, "DIRECTORY.TEST", "Directory test of " + realm + ": " + r.summary(), userId);

        DirectoryTestResponse resp = new DirectoryTestResponse();
        resp.setFileServerId(c.fs.getUuid());
        resp.setPassed(r.passed());
        resp.setSummary(r.summary());
        resp.setDirectoryState(state);
        for (PreflightResult.Check ch : r.checks) {
            DirectoryCheckResponse cr = new DirectoryCheckResponse();
            cr.setName(ch.name);
            cr.setTarget(ch.target);
            cr.setPassed(ch.ok);
            cr.setDetail(ch.detail);
            cr.setFix(ch.fix);
            resp.addCheck(cr);
        }
        return resp;
    }

    // ---------------------------------------------------------------- output parsing

    private static JsonNode parseObject(String out) {
        try {
            JsonNode n = MAPPER.readTree(StringUtils.defaultString(out).trim());
            return n != null && n.isObject() ? n : MAPPER.createObjectNode();
        } catch (java.io.IOException e) {
            return MAPPER.createObjectNode();
        }
    }

    private static String textOrNull(JsonNode o, String field) {
        JsonNode n = o.path(field);
        return n.isMissingNode() || n.isNull() || StringUtils.isBlank(n.asText()) ? null : n.asText();
    }
}
