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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSVO;
import org.apache.cloudstack.storage.sharedfs.dao.SharedFSDao;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerService;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAccess;
import org.apache.cloudstack.storage.sharedfs.smb.core.HistoryStore;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.CreateFileServerSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.DeleteFileServerSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.ListFileServerSnapshotPolicyCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.ListFileServerSnapshotsCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.RestoreFileShareFromSnapshotCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.command.UpdateFileServerSnapshotPolicyCmd;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileServerSnapshotPolicyResponse;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileServerSnapshotResponse;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.api.response.FileShareRestoreResponse;
import org.apache.commons.lang3.StringUtils;

import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.user.User;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.cloud.utils.concurrency.NamedThreadFactory;

/**
 * The snapshots area of File Shares: six commands, the schedule and the prune. The schedule runs on its own single-thread executor inside
 * {@link ManagedContextRunnable}: once a minute it asks every ready file server whether a scheduled snapshot is due (one attempt per slot, see
 * {@link SnapshotSchedule#due}) and works through the due ones one after the other, each bounded by the file server job timeout. A management server
 * that was down at a slot takes the missed snapshot as soon as it is back (one, for the newest missed slot).
 */
public class FileServerSnapshotServiceImpl extends ManagerBase implements FileServerSnapshotService, PluggableService, Configurable {
    public static final ConfigKey<Integer> MaxKeep = new ConfigKey<>("Advanced", Integer.class, "fileshares.snapshot.max.keep", "60",
            "Most scheduled snapshots a file server keeps (keephourly + keepdaily + keepweekly of its policy). At most 64 whatever the value, the Windows shadow copy limit.", true,
            ConfigKey.Scope.Domain);
    static final int TICK_SECONDS = 60;
    private static final long STALE_CREATING_SECONDS = 3600;
    private static final long PURGE_EVERY_SECONDS = 86400;

    @Inject
    private SharedFSDao sharedFSDao;
    @Inject
    private AccountManager accountMgr;
    @Inject
    private FileServerStore servers;
    @Inject
    private SnapshotStore store;
    @Inject
    private SnapshotEngine engine;
    @Inject
    private HistoryStore history;
    @Inject
    private FileSharesAccess access;
    @Inject
    private FileServerService fileServerService;

    private ScheduledExecutorService executor;
    private Instant lastPurge = Instant.EPOCH;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("FileShares-Snapshots"));
        return true;
    }

    @Override
    public boolean start() {
        executor.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    tick(Instant.now());
                } catch (RuntimeException e) {
                    logger.warn("File Shares snapshot schedule failed: {}", e.getMessage());
                }
            }
        }, TICK_SECONDS, TICK_SECONDS, TimeUnit.SECONDS);
        return true;
    }

    @Override
    public boolean stop() {
        executor.shutdownNow();
        return true;
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(CreateFileServerSnapshotCmd.class);
        cmds.add(DeleteFileServerSnapshotCmd.class);
        cmds.add(ListFileServerSnapshotsCmd.class);
        cmds.add(UpdateFileServerSnapshotPolicyCmd.class);
        cmds.add(ListFileServerSnapshotPolicyCmd.class);
        cmds.add(RestoreFileShareFromSnapshotCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return FileServerSnapshotService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {MaxKeep};
    }

    // ---------------------------------------------------------------- helpers

    /** The per-domain cap; a seam for tests. */
    int maxKeep(long domainId) {
        Integer v = MaxKeep.valueIn(domainId);
        return v == null ? 60 : v;
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(callerUserId(), caller().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            logger.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    /** The file server of a shared filesystem the caller may see; refuses a stranger's. */
    private FileServer visibleServer(Long sharedFsId) {
        SharedFSVO fs = sharedFsId == null ? null : sharedFSDao.findById(sharedFsId);
        FileServer s = fs == null ? null : servers.findBySharedFs(fs.getId());
        if (s == null) {
            throw refuse("File server not found");
        }
        accountMgr.checkAccess(caller(), null, false, fs);
        return s;
    }

    /** A file server the caller may change: visible, a Domain Admin of an enabled domain (or root), and running so the guest can be reached. */
    private SharedFSVO manageable(FileServer s) {
        SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
        access.requireManage(caller(), fs.getDomainId());
        return fs;
    }

    private static long runningVm(SharedFSVO fs) {
        if (fs.getState() != SharedFS.State.Ready || fs.getVmId() == null) {
            throw refuse("The file server is not running (state " + fs.getState() + "), start it first");
        }
        return fs.getVmId();
    }

    private FileServerSnapshotResponse toResponse(FileServer s, FileSnapshot n) {
        SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
        FileServerSnapshotResponse r = new FileServerSnapshotResponse();
        r.setId(n.uuid);
        r.setFileServerId(fs == null ? null : fs.getUuid());
        r.setGmtToken(n.token);
        r.setKind(n.kind);
        r.setState(n.state);
        r.setDescription(n.description);
        User u = n.userId == null ? null : accountMgr.getActiveUser(n.userId);
        r.setUsername(u == null ? null : u.getUsername());
        r.setCreated(date(n.time()));
        return r;
    }

    // ---------------------------------------------------------------- snapshots

    @Override
    public FileServerSnapshotResponse create(CreateFileServerSnapshotCmd cmd) {
        FileServer s = visibleServer(cmd.getFileServerId());
        SharedFSVO fs = manageable(s);
        long vmId = runningVm(fs);
        FileSnapshot n = engine.create(s, vmId, FileSnapshot.MANUAL, cmd.getDescription(), callerUserId(), Instant.now());
        event("FILESHARE.SNAPSHOT.CREATE", "Snapshot " + n.token + " of file server " + fs.getName());
        return toResponse(s, n);
    }

    @Override
    public void delete(DeleteFileServerSnapshotCmd cmd) {
        FileSnapshot n = store.findByUuid(cmd.getId());
        FileServer s = n == null ? null : servers.findById(n.serverId);
        if (s == null) {
            throw refuse("Snapshot not found");
        }
        SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
        accountMgr.checkAccess(caller(), null, false, fs);
        access.requireManage(caller(), fs.getDomainId());
        if (FileSnapshot.CREATING.equals(n.state) || FileSnapshot.FAILED.equals(n.state)) {
            throw refuse("The snapshot is " + n.state + " and cannot be deleted now");
        }
        engine.delete(s, runningVm(fs), n, callerUserId());
        event("FILESHARE.SNAPSHOT.DELETE", "Snapshot " + n.token + " of file server " + fs.getName());
    }

    @Override
    public ListResponse<FileServerSnapshotResponse> list(ListFileServerSnapshotsCmd cmd) {
        FileServer s = visibleServer(cmd.getFileServerId());
        String kind = StringUtils.trimToNull(cmd.getKind());
        if (kind != null && !FileSnapshot.SCHEDULED.equals(kind) && !FileSnapshot.MANUAL.equals(kind)) {
            throw refuse("kind must be scheduled or manual");
        }
        long start = cmd.getStartIndex() == null ? 0 : cmd.getStartIndex();
        long size = cmd.getPageSizeVal() == null ? 500 : cmd.getPageSizeVal();
        List<FileServerSnapshotResponse> out = new ArrayList<>();
        for (FileSnapshot n : store.list(s.id, StringUtils.trimToNull(cmd.getId()), kind, start, size)) {
            out.add(toResponse(s, n));
        }
        ListResponse<FileServerSnapshotResponse> page = new ListResponse<>();
        page.setResponses(out, (int) store.count(s.id, StringUtils.trimToNull(cmd.getId()), kind));
        return page;
    }

    // ---------------------------------------------------------------- policy

    private FileServerSnapshotPolicyResponse toResponse(FileServer s, SharedFSVO fs, SnapshotPolicy p) {
        Instant now = Instant.now();
        FileServerSnapshotPolicyResponse r = new FileServerSnapshotPolicyResponse();
        r.setFileServerId(fs.getUuid());
        r.setSchedule(p.schedule);
        r.setHours(p.hoursCsv());
        r.setDays(p.daysCsv());
        r.setTimezone(p.timezone);
        r.setKeepHourly(p.keepHourly);
        r.setKeepDaily(p.keepDaily);
        r.setKeepWeekly(p.keepWeekly);
        r.setMaxKeep(Math.min(maxKeep(fs.getDomainId()), SnapshotEngine.MAX_LIVE));
        r.setIsDefault(!p.stored);
        r.setNextRun(date(SnapshotSchedule.nextSlot(p, now)));
        r.setLastSuccess(date(store.lastSuccess(s.id)));
        r.setFailedRuns(store.consecutiveScheduledFailures(s.id));
        return r;
    }

    @Override
    public ListResponse<FileServerSnapshotPolicyResponse> getPolicy(ListFileServerSnapshotPolicyCmd cmd) {
        FileServer s = visibleServer(cmd.getFileServerId());
        SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
        List<FileServerSnapshotPolicyResponse> one = new ArrayList<>();
        one.add(toResponse(s, fs, store.policy(s.id)));
        ListResponse<FileServerSnapshotPolicyResponse> page = new ListResponse<>();
        page.setResponses(one, 1);
        return page;
    }

    @Override
    public FileServerSnapshotPolicyResponse updatePolicy(UpdateFileServerSnapshotPolicyCmd cmd) {
        FileServer s = visibleServer(cmd.getFileServerId());
        SharedFSVO fs = manageable(s);
        SnapshotPolicy next;
        try {
            next = SnapshotPolicy.merge(store.policy(s.id), cmd.getSchedule(), cmd.getHours(), cmd.getDays(), cmd.getTimezone(), cmd.getKeepHourly(), cmd.getKeepDaily(),
                    cmd.getKeepWeekly(), maxKeep(fs.getDomainId()));
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        store.savePolicy(s.id, next, callerUserId());
        history.record(s.id, null, "SNAPSHOT.POLICY", describe(next), callerUserId());
        event("FILESHARE.SNAPSHOT.POLICY", "Snapshot policy of file server " + fs.getName() + ": " + describe(next));
        if (fs.getState() == SharedFS.State.Ready && fs.getVmId() != null) {
            queuePrune(s, fs.getVmId(), next, maxKeep(fs.getDomainId()), callerUserId());
            fileServerService.resyncAsync(fs.getId());
        }
        return toResponse(s, fs, next);
    }

    private static String describe(SnapshotPolicy p) {
        if (p.isOff()) {
            return "scheduled snapshots off";
        }
        return p.schedule + " at " + p.hoursCsv() + " on " + p.daysCsv() + " (" + p.timezone + "), keeping " + p.keepHourly + " newest, " + p.keepDaily + " daily, " + p.keepWeekly + " weekly";
    }

    private void queuePrune(FileServer s, long vmId, SnapshotPolicy p, int maxKeep, Long userId) {
        try {
            executor.submit(new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    engine.pruneQuietly(s, vmId, p, maxKeep, userId);
                }
            });
        } catch (RuntimeException e) {
            logger.warn("Could not queue the prune of file server {}: {}", s.uuid, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- restore

    @Override
    public FileShareRestoreResponse restore(RestoreFileShareFromSnapshotCmd cmd) {
        SnapshotStore.ShareRef share = store.findShare(StringUtils.trimToEmpty(cmd.getShareId()));
        FileSnapshot n = store.findByUuid(StringUtils.trimToEmpty(cmd.getSnapshotId()));
        FileServer s = share == null ? null : servers.findById(share.serverId);
        if (s == null) {
            throw refuse("File share not found");
        }
        if (n == null) {
            throw refuse("Snapshot not found");
        }
        SharedFSVO fs = sharedFSDao.findById(s.sharedFsId);
        accountMgr.checkAccess(caller(), null, false, fs);
        access.requireManage(caller(), fs.getDomainId());
        if (n.serverId != s.id) {
            throw refuse("The snapshot belongs to another file server than the share");
        }
        if (!FileSnapshot.READY.equals(n.state)) {
            throw refuse("The snapshot is " + n.state + " and cannot be restored from");
        }
        if (!"ready".equals(share.state)) {
            throw refuse("The share is " + share.state + ", restore into it once it is ready");
        }
        String path;
        try {
            path = SnapshotEngine.normalisePath(cmd.getPath());
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        SnapshotEngine.Restored done = engine.restore(s, runningVm(fs), share, n, path, store.policy(s.id).zone(), callerUserId(), Instant.now());
        event("FILESHARE.SNAPSHOT.RESTORE", "Restored share " + share.name + " of file server " + fs.getName() + " from snapshot " + n.token + " into " + done.folder);
        FileShareRestoreResponse r = new FileShareRestoreResponse();
        r.setFileServerId(fs.getUuid());
        r.setShareId(share.uuid);
        r.setSnapshotId(n.uuid);
        r.setFolder(done.folder);
        r.setPath(path);
        r.setDetail(done.detail);
        return r;
    }

    // ---------------------------------------------------------------- the schedule

    /** One pass of the schedule: take every due scheduled snapshot, then housekeeping. Public to the package for tests. */
    void tick(Instant now) {
        store.failStaleCreating(now.minusSeconds(STALE_CREATING_SECONDS));
        Map<Long, Instant> last = store.lastScheduledAttempts();
        for (SnapshotStore.Candidate c : store.candidates()) {
            if (!SnapshotSchedule.due(c.policy, now, last.get(c.serverId), c.serverCreated)) {
                continue;
            }
            FileServer s = servers.findById(c.serverId);
            SharedFSVO fs = sharedFSDao.findById(c.sharedFsId);
            if (s == null || fs == null || fs.getVmId() == null || fs.getState() != SharedFS.State.Ready) {
                continue;
            }
            engine.runScheduled(s, fs.getVmId(), c.policy, maxKeep(fs.getDomainId()), now);
        }
        if (now.isAfter(lastPurge.plusSeconds(PURGE_EVERY_SECONDS))) {
            lastPurge = now;
            store.purgeRemoved();
        }
    }
}
