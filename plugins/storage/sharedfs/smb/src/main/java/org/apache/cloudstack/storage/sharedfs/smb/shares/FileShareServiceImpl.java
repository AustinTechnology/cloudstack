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
package org.apache.cloudstack.storage.sharedfs.smb.shares;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSVO;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAccess;
import org.apache.cloudstack.storage.sharedfs.smb.core.HistoryStore;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.CreateFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.DeleteFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.ListFileSharesCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.command.UpdateFileShareCmd;
import org.apache.cloudstack.storage.sharedfs.smb.shares.api.response.FileShareResponse;
import org.apache.commons.lang3.StringUtils;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The manager of the shares lane. A share change is: validate, write the row, run one {@code share.*} job that sends the whole desired state to the
 * gateway ({@link FileServerAgent#converge}), then check the status the agent reported for that share (see {@link ShareStatus}). The state of a
 * row says how far it got: creating, ready, deleting or failed.
 */
public class FileShareServiceImpl extends ManagerBase implements FileShareService, PluggableService {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    private SharedFSDao sharedFSDao;
    @Inject
    private AccountManager accountMgr;
    @Inject
    private DomainDao domainDao;
    @Inject
    private FileServerStore servers;
    @Inject
    private HistoryStore history;
    @Inject
    private FileSharesAccess access;
    @Inject
    private FileServerAgent agent;
    @Inject
    private ShareStore shares;

    /** A file server with its shared filesystem, looked up once per call. */
    private static final class Ctx {
        final FileServer server;
        final SharedFSVO fs;

        Ctx(FileServer server, SharedFSVO fs) {
            this.server = server;
            this.fs = fs;
        }
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(CreateFileShareCmd.class);
        cmds.add(ListFileSharesCmd.class);
        cmds.add(UpdateFileShareCmd.class);
        cmds.add(DeleteFileShareCmd.class);
        return cmds;
    }

    // ---------------------------------------------------------------- helpers

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private static ServerApiException badParameter(IllegalArgumentException e) {
        return new ServerApiException(ApiErrorCode.PARAM_ERROR, e.getMessage());
    }

    private static ServerApiException failed(String what, RuntimeException e) {
        return new ServerApiException(ApiErrorCode.INTERNAL_ERROR, what + ": " + e.getMessage());
    }

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    private static Date date(java.time.Instant i) {
        return i == null ? null : Date.from(i);
    }

    /** The file server of a shared filesystem the caller may see; refuses a stranger's. */
    private Ctx serverOf(Long sharedFsId) {
        SharedFSVO fs = sharedFsId == null ? null : sharedFSDao.findById(sharedFsId);
        FileServer s = fs == null ? null : servers.findBySharedFs(fs.getId());
        if (s == null) {
            throw refuse("File server not found");
        }
        accountMgr.checkAccess(caller(), null, false, fs);
        return new Ctx(s, fs);
    }

    /** The share with this UUID and its file server, if the caller may see them. */
    private FileShare visibleShare(String uuid, Ctx[] out) {
        FileShare sh = StringUtils.isBlank(uuid) ? null : shares.findByUuid(uuid);
        FileServer s = sh == null ? null : servers.findById(sh.serverId);
        SharedFSVO fs = s == null ? null : sharedFSDao.findById(s.sharedFsId);
        if (fs == null) {
            throw refuse("File share not found");
        }
        accountMgr.checkAccess(caller(), null, false, fs);
        out[0] = new Ctx(s, fs);
        return sh;
    }

    private static void requireRunning(Ctx c) {
        if (c.fs.getState() != SharedFS.State.Ready || c.fs.getVmId() == null) {
            throw refuse("The file server must be running to change its shares (state " + c.fs.getState() + ")");
        }
    }

    private static void requireJoined(Ctx c) {
        if (!"joined".equals(c.server.directoryState)) {
            throw refuse("Join the file server to your directory before creating shares or setting their permissions (directory state: " + c.server.directoryState + ")");
        }
    }

    private static String json(Map<String, Object> m) {
        try {
            return MAPPER.writeValueAsString(m);
        } catch (JsonProcessingException e) {
            throw new CloudRuntimeException("Cannot render the request", e);
        }
    }

    private static String requestOf(FileShare s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("share", s.name);
        m.put("abe", s.abe);
        m.put("quotaBytes", s.quotaBytes);
        m.put("acl", s.acl.toMap());
        return json(m);
    }

    /**
     * Sends the desired state to the gateway as one job and checks what the agent reported for the share: with {@code mustExist} it has to be
     * there and ok, otherwise it has to be gone. Throws {@link CloudRuntimeException} with the reason.
     */
    private void converge(Ctx c, String kind, String requestJson, String shareName, boolean mustExist) {
        final long vmId = c.fs.getVmId();
        final FileServerFlavor flavor = agent.requireFlavor(c.server);
        agent.run(c.server.id, kind, requestJson, callerUserId(), null, job -> {
            agent.waitForGuestAgent(vmId);
            return agent.converge(c.server, vmId, flavor);
        });
        FileServer fresh = servers.findById(c.server.id);
        ShareStatus.Entry e = ShareStatus.parse(fresh == null ? null : fresh.lastStatusJson).get(shareName);
        if (mustExist) {
            if (e == null) {
                throw new CloudRuntimeException("The gateway did not report the share " + shareName + " after applying it");
            }
            if (!e.ok) {
                throw new CloudRuntimeException("The gateway could not apply the share " + shareName + ": " + StringUtils.defaultIfBlank(e.error, "no reason given"));
            }
        } else if (e != null) {
            throw new CloudRuntimeException("The gateway still reports the share " + shareName + " after removing it" + (e.error == null ? "" : ": " + e.error));
        }
    }

    // ---------------------------------------------------------------- create

    @Override
    public FileShareResponse create(CreateFileShareCmd cmd) {
        Ctx c = serverOf(cmd.getFileServerId());
        access.requireManage(caller(), c.fs.getDomainId());
        FileShare sh = new FileShare();
        try {
            sh.name = ShareRules.name(cmd.getName());
            sh.path = ShareRules.path(sh.name);
            sh.description = ShareRules.description(cmd.getDescription());
            sh.abe = cmd.getAbe() == null || cmd.getAbe();
            sh.quotaBytes = cmd.getQuotaBytes();
            ShareRules.quota(sh.quotaBytes, c.server.capacityBytes, null);
            sh.acl = aclOf(cmd.getFullControl(), cmd.getChange(), cmd.getRead(), Acl.defaults());
        } catch (IllegalArgumentException e) {
            throw badParameter(e);
        }
        requireRunning(c);
        requireJoined(c);
        if (shares.countForServer(c.server.id) >= ShareRules.MAX_SHARES_PER_SERVER) {
            throw refuse("A file server holds at most " + ShareRules.MAX_SHARES_PER_SERVER + " shares");
        }
        if (shares.findByName(c.server.id, sh.name) != null) {
            throw refuse("The file server already has a share named " + sh.name);
        }
        sh.serverId = c.server.id;
        sh.state = FileShare.CREATING;
        try {
            shares.insert(sh);
        } catch (CloudRuntimeException e) {
            if (shares.findByName(c.server.id, sh.name) != null) {
                throw refuse("The file server already has a share named " + sh.name);
            }
            throw e;
        }
        history.record(c.server.id, sh.id, "SHARE.CREATE", "Share " + sh.name + " requested" + (sh.quotaBytes == null ? "" : " with a quota of " + sh.quotaBytes + " bytes"),
                callerUserId());
        try {
            converge(c, "share.create", requestOf(sh), sh.name, true);
        } catch (RuntimeException e) {
            shares.setState(sh.id, FileShare.FAILED);
            history.record(c.server.id, sh.id, "SHARE.CREATE.FAILED", "Share " + sh.name + " could not be created: " + e.getMessage(), callerUserId());
            throw failed("Could not create the share " + sh.name + " (delete it to try again)", e);
        }
        shares.setState(sh.id, FileShare.READY);
        sh.state = FileShare.READY;
        history.record(c.server.id, sh.id, "SHARE.CREATE.DONE", "Share " + sh.name + " created", callerUserId());
        return toResponse(sh, c, new HashMap<>());
    }

    /** The lists supplied on a create or update; lists that were not supplied keep {@code base}'s, and a create without full control gets the default group. */
    private static Acl aclOf(String fullControl, String change, String read, Acl base) {
        Acl acl = new Acl(fullControl == null ? base.fullControl : ShareRules.principals("fullcontrol", fullControl), change == null ? base.change
                : ShareRules.principals("change", change), read == null ? base.read : ShareRules.principals("read", read));
        ShareRules.disjoint(acl);
        return acl;
    }

    // ---------------------------------------------------------------- update

    @Override
    public FileShareResponse update(UpdateFileShareCmd cmd) {
        Ctx[] ctx = new Ctx[1];
        FileShare sh = visibleShare(cmd.getId(), ctx);
        Ctx c = ctx[0];
        access.requireManage(caller(), c.fs.getDomainId());
        boolean aclSupplied = cmd.getFullControl() != null || cmd.getChange() != null || cmd.getRead() != null;
        if (cmd.getDescription() == null && cmd.getAbe() == null && cmd.getQuotaBytes() == null && !aclSupplied) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Nothing to change: give description, abe, quotabytes or a permission list");
        }
        if (!FileShare.READY.equals(sh.state)) {
            throw refuse("Only a share in state ready can be changed (this one is " + sh.state + ")");
        }
        String description = sh.description;
        boolean abe = sh.abe;
        Long quota = sh.quotaBytes;
        Acl acl = sh.acl;
        int generation = sh.aclGeneration;
        try {
            if (cmd.getDescription() != null) {
                description = ShareRules.description(cmd.getDescription());
            }
            if (cmd.getAbe() != null) {
                abe = cmd.getAbe();
            }
            if (cmd.getQuotaBytes() != null) {
                quota = cmd.getQuotaBytes() == 0 ? null : cmd.getQuotaBytes();
                ShareStatus.Entry now = ShareStatus.parse(c.server.lastStatusJson).get(sh.name);
                ShareRules.quota(quota, c.server.capacityBytes, now == null ? null : now.usedBytes);
            }
            if (aclSupplied) {
                acl = aclOf(cmd.getFullControl(), cmd.getChange(), cmd.getRead(), sh.acl);
                generation = sh.aclGeneration + 1;
            }
        } catch (IllegalArgumentException e) {
            throw badParameter(e);
        }
        requireRunning(c);
        if (aclSupplied) {
            requireJoined(c);
        }
        final String oldAclJson = sh.acl.toJson();
        FileShare updated = new FileShare();
        updated.id = sh.id;
        updated.serverId = sh.serverId;
        updated.name = sh.name;
        updated.abe = abe;
        updated.quotaBytes = quota;
        updated.acl = acl;
        shares.updateSettings(sh.id, description, abe, quota, acl.toJson(), generation);
        try {
            converge(c, "share.update", requestOf(updated), sh.name, true);
        } catch (RuntimeException e) {
            shares.updateSettings(sh.id, sh.description, sh.abe, sh.quotaBytes, oldAclJson, sh.aclGeneration);
            history.record(c.server.id, sh.id, "SHARE.UPDATE.FAILED", "Share " + sh.name + " could not be changed: " + e.getMessage(), callerUserId());
            throw failed("Could not change the share " + sh.name + "; its settings are as before", e);
        }
        history.record(c.server.id, sh.id, "SHARE.UPDATE", describeUpdate(sh, description, abe, quota, aclSupplied), callerUserId());
        sh.description = description;
        sh.abe = abe;
        sh.quotaBytes = quota;
        sh.acl = acl;
        sh.aclGeneration = generation;
        return toResponse(sh, c, new HashMap<>());
    }

    private static String describeUpdate(FileShare before, String description, boolean abe, Long quota, boolean aclSupplied) {
        List<String> parts = new ArrayList<>();
        if (!StringUtils.equals(StringUtils.defaultString(before.description), StringUtils.defaultString(description))) {
            parts.add("description");
        }
        if (before.abe != abe) {
            parts.add("access based enumeration " + (abe ? "on" : "off"));
        }
        if (!java.util.Objects.equals(before.quotaBytes, quota)) {
            parts.add(quota == null ? "quota removed (was " + before.quotaBytes + " bytes)" : "quota " + (before.quotaBytes == null ? "none" : before.quotaBytes) + " to " + quota + " bytes");
        }
        if (aclSupplied) {
            parts.add("root permissions re-applied");
        }
        return "Share " + before.name + ": " + (parts.isEmpty() ? "no change" : String.join(", ", parts));
    }

    // ---------------------------------------------------------------- delete

    @Override
    public void delete(DeleteFileShareCmd cmd) {
        Ctx[] ctx = new Ctx[1];
        FileShare sh = visibleShare(cmd.getId(), ctx);
        Ctx c = ctx[0];
        access.requireManage(caller(), c.fs.getDomainId());
        requireRunning(c);
        shares.setState(sh.id, FileShare.DELETING);
        history.record(c.server.id, sh.id, "SHARE.DELETE", "Deleting share " + sh.name + " and its data", callerUserId());
        try {
            converge(c, "share.delete", json(Map.of("share", sh.name)), sh.name, false);
        } catch (RuntimeException e) {
            history.record(c.server.id, sh.id, "SHARE.DELETE.FAILED", "Share " + sh.name + " could not be deleted: " + e.getMessage(), callerUserId());
            throw failed("Could not delete the share " + sh.name + " (it stays in state deleting; run the delete again)", e);
        }
        shares.markRemoved(sh.id);
        history.record(c.server.id, sh.id, "SHARE.DELETE.DONE", "Share " + sh.name + " deleted", callerUserId());
    }

    // ---------------------------------------------------------------- read

    @Override
    public ListResponse<FileShareResponse> list(ListFileSharesCmd cmd) {
        Account c = caller();
        List<Long> domains = null;
        Long account = null;
        Long serverId = null;
        Map<Long, Ctx> cache = new HashMap<>();
        if (cmd.getFileServerId() != null) {
            Ctx one = serverOf(cmd.getFileServerId());
            serverId = one.server.id;
            cache.put(serverId, one);
        } else {
            domains = access.visibleDomainIds(c);
            account = access.restrictToAccount(c);
        }
        long start = cmd.getStartIndex() == null ? 0 : cmd.getStartIndex();
        long size = cmd.getPageSizeVal() == null ? 500 : cmd.getPageSizeVal();
        List<FileShareResponse> out = new ArrayList<>();
        Map<Long, ShareStatus> statuses = new HashMap<>();
        for (FileShare sh : shares.list(domains, account, serverId, cmd.getShareId(), cmd.getKeyword(), start, size)) {
            Ctx sc = cache.get(sh.serverId);
            if (sc == null) {
                FileServer s = servers.findById(sh.serverId);
                SharedFSVO fs = s == null ? null : sharedFSDao.findById(s.sharedFsId);
                if (fs == null) {
                    continue;
                }
                sc = new Ctx(s, fs);
                cache.put(sh.serverId, sc);
            }
            out.add(toResponse(sh, sc, statuses));
        }
        ListResponse<FileShareResponse> page = new ListResponse<>();
        page.setResponses(out, (int) shares.count(domains, account, serverId, cmd.getShareId(), cmd.getKeyword()));
        return page;
    }

    private FileShareResponse toResponse(FileShare sh, Ctx c, Map<Long, ShareStatus> statuses) {
        ShareStatus st = statuses.computeIfAbsent(c.server.id, k -> ShareStatus.parse(c.server.lastStatusJson));
        ShareStatus.Entry e = st.get(sh.name);
        FileShareResponse r = new FileShareResponse();
        r.setId(sh.uuid);
        r.setFileServerId(c.fs.getUuid());
        r.setFileServerName(c.fs.getName());
        r.setName(sh.name);
        r.setDescription(sh.description);
        r.setPath(sh.path);
        r.setUncPath("\\\\" + StringUtils.defaultIfBlank(c.server.fqdn, c.server.hostname) + "\\" + sh.name);
        r.setAbe(sh.abe);
        r.setQuotaBytes(sh.quotaBytes);
        r.setUsedBytes(e == null ? null : e.usedBytes);
        r.setFullControl(String.join(",", sh.acl.fullControl));
        r.setChange(String.join(",", sh.acl.change));
        r.setRead(String.join(",", sh.acl.read));
        r.setState(sh.state);
        r.setError(e != null && !e.ok ? e.error : null);
        Account a = accountMgr.getAccount(c.fs.getAccountId());
        r.setAccount(a == null ? null : a.getAccountName());
        DomainVO d = domainDao.findByIdIncludingRemoved(c.fs.getDomainId());
        r.setDomainId(d == null ? null : d.getUuid());
        r.setDomain(d == null ? null : d.getName());
        r.setCreated(date(sh.created));
        return r;
    }
}
