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
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** {@code fileshare_event}: the History tab (DESIGN 9.3). Recording never fails the operation it describes. */
public class HistoryStore {
    private static final Logger LOG = LogManager.getLogger(HistoryStore.class);

    /** A History row. */
    public static class Event {
        public String uuid;
        public long serverId;
        public Long shareId;
        public String type;
        public String description;
        public Long userId;
        public Instant created;
    }

    public void record(long serverId, Long shareId, String type, String description, Long userId) {
        try {
            FileSharesDb.insert("INSERT INTO cloud.fileshare_event (uuid, server_id, share_id, type, description, user_id, created) VALUES (?,?,?,?,?,?,?)",
                    UUID.randomUUID().toString(), serverId, shareId, StringUtils.abbreviate(type, 64), StringUtils.abbreviate(Redact.text(description), 1024), userId,
                    Instant.now());
        } catch (RuntimeException e) {
            LOG.warn("Could not record File Shares history for server {}: {}", serverId, e.getMessage());
        }
    }

    public List<Event> list(long serverId, Long shareId, long offset, long limit) {
        List<Object> params = new ArrayList<>();
        String where = "server_id = ?";
        params.add(serverId);
        if (shareId != null) {
            where += " AND share_id = ?";
            params.add(shareId);
        }
        params.add(limit);
        params.add(offset);
        List<Event> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query("SELECT uuid, server_id, share_id, type, description, user_id, created FROM cloud.fileshare_event WHERE " + where
                + " ORDER BY created DESC, id DESC LIMIT ? OFFSET ?", params.toArray())) {
            Event e = new Event();
            e.uuid = r.str("uuid");
            e.serverId = r.lng("server_id", 0);
            e.shareId = r.lng("share_id");
            e.type = r.str("type");
            e.description = r.str("description");
            e.userId = r.lng("user_id");
            e.created = r.instant("created");
            out.add(e);
        }
        return out;
    }

    public long count(long serverId, Long shareId) {
        FileSharesDb.Row r = shareId == null
                ? FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_event WHERE server_id = ?", serverId)
                : FileSharesDb.queryOne("SELECT COUNT(*) AS n FROM cloud.fileshare_event WHERE server_id = ? AND share_id = ?", serverId, shareId);
        return r == null ? 0 : r.lng("n", 0);
    }
}
