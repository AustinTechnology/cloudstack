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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.crypt.DBEncryptionUtil;

/**
 * {@code fileshare_job}: one row per piece of guest-agent work, with the states Running, Completed, Failed and TimedOut (DESIGN 7.2).
 *
 * <p>Credential handling (DESIGN 6.2, P7): a job may carry one transient secret (the AD join password). It is encrypted with
 * {@link DBEncryptionUtil} into {@code secret_enc}, never into {@code request_json}, never into {@code async_job}, never returned by any
 * list command, and wiped when the job ends or, at the latest, one hour after it started ({@link #sweep}).</p>
 */
public class JobStore {
    public static final String RUNNING = "Running";
    public static final String COMPLETED = "Completed";
    public static final String FAILED = "Failed";
    public static final String TIMED_OUT = "TimedOut";
    /** Longest a transient secret may stay in the database. */
    public static final long SECRET_TTL_SECONDS = 3600;
    static final String Q_WIPE_SECRETS = "UPDATE cloud.fileshare_job SET secret_enc = NULL WHERE secret_enc IS NOT NULL AND (expires < ? OR state <> 'Running')";
    static final String Q_TIME_OUT_OTHER_KINDS = "UPDATE cloud.fileshare_job SET state = 'TimedOut', secret_enc = NULL, finished = ?, "
            + "result_json = 'The job did not finish in time' WHERE state = 'Running' AND kind <> ? AND created < ?";
    static final String Q_TIME_OUT_KIND = "UPDATE cloud.fileshare_job SET state = 'TimedOut', secret_enc = NULL, finished = ?, "
            + "result_json = 'The job did not finish in time' WHERE state = 'Running' AND kind = ? AND created < ?";

    /** A row of {@code fileshare_job}, without the secret. */
    public static class Job {
        public long id;
        public String uuid;
        public long serverId;
        public String kind;
        public String state;
        public Long userId;
        public String requestJson;
        public String resultJson;
        public Instant created;
        public Instant finished;
    }

    private static final String COLUMNS = "id, uuid, server_id, kind, state, user_id, request_json, result_json, created, finished";

    /** Starts a job. {@code requestJson} is redacted before it is stored; {@code secret} (nullable) is stored encrypted and only here. */
    public Job start(long serverId, String kind, String requestJson, Long userId, String secret) {
        Job j = new Job();
        j.uuid = UUID.randomUUID().toString();
        j.serverId = serverId;
        j.kind = StringUtils.abbreviate(kind, 64);
        j.state = RUNNING;
        j.userId = userId;
        j.requestJson = Redact.text(requestJson);
        j.created = Instant.now();
        String enc = secret == null ? null : DBEncryptionUtil.encrypt(secret);
        Instant expires = secret == null ? null : j.created.plusSeconds(SECRET_TTL_SECONDS);
        j.id = FileSharesDb.insert("INSERT INTO cloud.fileshare_job (uuid, server_id, kind, state, user_id, request_json, secret_enc, expires, created) VALUES (?,?,?,?,?,?,?,?,?)",
                j.uuid, serverId, j.kind, RUNNING, userId, j.requestJson, enc, expires, j.created);
        return j;
    }

    /** The decrypted secret of a running job, or null. The caller passes it on and never logs it. */
    public String secretOf(long jobId) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT secret_enc FROM cloud.fileshare_job WHERE id = ? AND state = 'Running' AND secret_enc IS NOT NULL", jobId);
        return r == null ? null : DBEncryptionUtil.decrypt(r.str("secret_enc"));
    }

    /** Ends the job and wipes its secret in the same statement. */
    public void finish(long jobId, String state, String resultJson) {
        FileSharesDb.update("UPDATE cloud.fileshare_job SET state = ?, result_json = ?, secret_enc = NULL, finished = ? WHERE id = ?", state,
                Redact.text(StringUtils.abbreviate(resultJson, 60000)), Instant.now(), jobId);
    }

    public boolean hasRunning(long serverId) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_job WHERE server_id = ? AND state = 'Running'", serverId);
        return r != null && r.lng("n", 0) > 0;
    }

    public List<Job> list(long serverId, String state, long offset, long limit) {
        List<Object> params = new ArrayList<>();
        String where = "server_id = ?";
        params.add(serverId);
        if (StringUtils.isNotBlank(state)) {
            where += " AND state = ?";
            params.add(state);
        }
        params.add(limit);
        params.add(offset);
        List<Job> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query("SELECT " + COLUMNS + " FROM cloud.fileshare_job WHERE " + where + " ORDER BY created DESC, id DESC LIMIT ? OFFSET ?",
                params.toArray())) {
            Job j = new Job();
            j.id = r.lng("id", 0);
            j.uuid = r.str("uuid");
            j.serverId = r.lng("server_id", 0);
            j.kind = r.str("kind");
            j.state = r.str("state");
            j.userId = r.lng("user_id");
            j.requestJson = r.str("request_json");
            j.resultJson = r.str("result_json");
            j.created = r.instant("created");
            j.finished = r.instant("finished");
            out.add(j);
        }
        return out;
    }

    public long count(long serverId, String state) {
        FileSharesDb.Row r = StringUtils.isBlank(state)
                ? FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_job WHERE server_id = ?", serverId)
                : FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_job WHERE server_id = ? AND state = ?", serverId, state);
        return r == null ? 0 : r.lng("n", 0);
    }

    /**
     * Housekeeping, run by the manager's sweeper: wipes any secret that outlived its job or its hour, and marks a Running job older than
     * {@code timeoutSeconds} (plus a minute) as TimedOut, which also wipes its secret. Returns the number of rows changed.
     */
    public int sweep(int timeoutSeconds) {
        return sweep(timeoutSeconds, FileSharesConfig.RESTORE_JOB_KIND, timeoutSeconds);
    }

    /** As {@link #sweep(int)}, but jobs of {@code longKind} (restores) get {@code longTimeoutSeconds} instead. */
    public int sweep(int timeoutSeconds, String longKind, int longTimeoutSeconds) {
        Instant now = Instant.now();
        int wiped = FileSharesDb.update(Q_WIPE_SECRETS, now);
        int timedOut = FileSharesDb.update(Q_TIME_OUT_OTHER_KINDS, now, longKind, now.minusSeconds((long) timeoutSeconds + 60));
        timedOut += FileSharesDb.update(Q_TIME_OUT_KIND, now, longKind, now.minusSeconds((long) longTimeoutSeconds + 60));
        return wiped + timedOut;
    }
}
