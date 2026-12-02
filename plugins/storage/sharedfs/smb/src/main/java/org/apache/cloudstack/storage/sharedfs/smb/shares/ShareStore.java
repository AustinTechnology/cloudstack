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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesDb;
import org.apache.commons.lang3.StringUtils;

/**
 * Plain JDBC over {@code cloud.fileshare_share} (DESIGN 3.5). Every query joins the live server and the live shared filesystem, so the shares of
 * a file server that was expunged are never returned, whatever happened to their rows. Every statement is covered by the integration card's
 * EXPLAIN audit.
 */
public class ShareStore {
    static final String COLUMNS = "sh.id, sh.uuid, sh.server_id, sh.name, sh.path, sh.description, sh.abe, sh.quota_bytes, sh.acl_json, sh.acl_generation, sh.state, sh.created";
    static final String LIVE = " FROM cloud.fileshare_share sh JOIN cloud.fileshare_server fs ON fs.id = sh.server_id JOIN cloud.shared_filesystem sf ON sf.id = fs.sharedfs_id "
            + "WHERE sh.removed IS NULL AND fs.removed IS NULL AND sf.removed IS NULL";

    /** Inserts a share; the unique key on (server, live name) refuses a duplicate even when two calls race. */
    public FileShare insert(FileShare s) {
        s.uuid = UUID.randomUUID().toString();
        s.created = Instant.now();
        s.id = FileSharesDb.insert("INSERT INTO cloud.fileshare_share (uuid, server_id, name, live_name, path, description, abe, quota_bytes, acl_json, acl_generation, state, "
                + "created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)", s.uuid, s.serverId, s.name, s.name.toLowerCase(Locale.ROOT), s.path, s.description, s.abe, s.quotaBytes,
                s.acl.toJson(), s.aclGeneration, s.state, s.created);
        return s;
    }

    public FileShare findByUuid(String uuid) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT " + COLUMNS + LIVE + " AND sh.uuid = ?", uuid);
        return r == null ? null : FileShare.of(r);
    }

    public FileShare findByName(long serverId, String name) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT " + COLUMNS + LIVE + " AND sh.server_id = ? AND sh.live_name = ?", serverId, name.toLowerCase(Locale.ROOT));
        return r == null ? null : FileShare.of(r);
    }

    /** Every live share of a server, by name; what the desired state is built from. */
    public List<FileShare> listForServer(long serverId) {
        List<FileShare> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query("SELECT " + COLUMNS + LIVE + " AND sh.server_id = ? ORDER BY sh.name", serverId)) {
            out.add(FileShare.of(r));
        }
        return out;
    }

    public long countForServer(long serverId) {
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT COUNT(*) AS n" + LIVE + " AND sh.server_id = ?", serverId);
        return r == null ? 0 : r.lng("n", 0);
    }

    /**
     * Shares visible to the caller. {@code domainIds} null means every domain; {@code accountId} non-null restricts to one account;
     * {@code serverId} and {@code uuid} narrow to one server or one share.
     */
    public List<FileShare> list(List<Long> domainIds, Long accountId, Long serverId, String uuid, String keyword, long offset, long limit) {
        List<Object> params = new ArrayList<>();
        String where = filter(domainIds, accountId, serverId, uuid, keyword, params);
        params.add(limit);
        params.add(offset);
        List<FileShare> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query("SELECT " + COLUMNS + LIVE + where + " ORDER BY sh.created DESC, sh.id DESC LIMIT ? OFFSET ?", params.toArray())) {
            out.add(FileShare.of(r));
        }
        return out;
    }

    public long count(List<Long> domainIds, Long accountId, Long serverId, String uuid, String keyword) {
        List<Object> params = new ArrayList<>();
        String where = filter(domainIds, accountId, serverId, uuid, keyword, params);
        FileSharesDb.Row r = FileSharesDb.queryOne("SELECT COUNT(*) AS n" + LIVE + where, params.toArray());
        return r == null ? 0 : r.lng("n", 0);
    }

    private static String filter(List<Long> domainIds, Long accountId, Long serverId, String uuid, String keyword, List<Object> params) {
        StringBuilder w = new StringBuilder();
        if (domainIds != null) {
            if (domainIds.isEmpty()) {
                w.append(" AND 1 = 0");
            } else {
                w.append(" AND sf.domain_id IN (");
                for (int i = 0; i < domainIds.size(); i++) {
                    w.append(i == 0 ? "?" : ",?");
                    params.add(domainIds.get(i));
                }
                w.append(")");
            }
        }
        if (accountId != null) {
            w.append(" AND sf.account_id = ?");
            params.add(accountId);
        }
        if (serverId != null) {
            w.append(" AND sh.server_id = ?");
            params.add(serverId);
        }
        if (StringUtils.isNotBlank(uuid)) {
            w.append(" AND sh.uuid = ?");
            params.add(uuid);
        }
        if (StringUtils.isNotBlank(keyword)) {
            w.append(" AND (sh.name LIKE ? OR sh.description LIKE ?)");
            params.add("%" + keyword + "%");
            params.add("%" + keyword + "%");
        }
        return w.toString();
    }

    public void setState(long id, String state) {
        FileSharesDb.update("UPDATE cloud.fileshare_share SET state = ? WHERE id = ?", state, id);
    }

    /** Sets the four editable values exactly as given (the caller computes the new ones, or passes the old ones back to revert). */
    public void updateSettings(long id, String description, boolean abe, Long quotaBytes, String aclJson, int aclGeneration) {
        FileSharesDb.update("UPDATE cloud.fileshare_share SET description = ?, abe = ?, quota_bytes = ?, acl_json = ?, acl_generation = ? WHERE id = ?", description, abe,
                quotaBytes, aclJson, aclGeneration, id);
    }

    /** Soft delete; the live name is released so the name can be used again. */
    public void markRemoved(long id) {
        FileSharesDb.update("UPDATE cloud.fileshare_share SET removed = ?, live_name = NULL WHERE id = ? AND removed IS NULL", Instant.now(), id);
    }
}
