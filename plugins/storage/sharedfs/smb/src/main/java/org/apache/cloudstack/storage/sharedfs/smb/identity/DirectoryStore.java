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
import java.util.UUID;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesDb;

/**
 * {@code cloud.fileshare_directory}: what the identity lane keeps per file server next to core's {@code fileshare_server} columns. Holds the
 * optional file share admins group and the last directory test (checks only, never a credential). The join account's name and password are
 * not stored.
 */
public class DirectoryStore {
    static final String SELECT = "SELECT admin_group, last_test_json, last_test_at FROM cloud.fileshare_directory WHERE server_id = ?";
    static final String UPSERT_GROUP = "INSERT INTO cloud.fileshare_directory (uuid, server_id, admin_group, created) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE admin_group = ?";
    static final String UPSERT_TEST = "INSERT INTO cloud.fileshare_directory (uuid, server_id, last_test_json, last_test_at, created) VALUES (?,?,?,?,?) "
            + "ON DUPLICATE KEY UPDATE last_test_json = ?, last_test_at = ?";
    static final String DELETE = "DELETE FROM cloud.fileshare_directory WHERE server_id = ?";

    /** The stored detail of a server. */
    public static class Detail {
        public String adminGroup;
        public String lastTestJson;
        public Instant lastTestAt;
    }

    /** The stored detail, or null when nothing was ever stored. */
    public Detail find(long serverId) {
        FileSharesDb.Row r = FileSharesDb.queryOne(SELECT, serverId);
        if (r == null) {
            return null;
        }
        Detail d = new Detail();
        d.adminGroup = r.str("admin_group");
        d.lastTestJson = r.str("last_test_json");
        d.lastTestAt = r.instant("last_test_at");
        return d;
    }

    public String adminGroup(long serverId) {
        Detail d = find(serverId);
        return d == null ? null : d.adminGroup;
    }

    public void setAdminGroup(long serverId, String group) {
        FileSharesDb.update(UPSERT_GROUP, UUID.randomUUID().toString(), serverId, group, Instant.now(), group);
    }

    public void saveTest(long serverId, String json) {
        Instant now = Instant.now();
        FileSharesDb.update(UPSERT_TEST, UUID.randomUUID().toString(), serverId, json, now, now, json, now);
    }

    /** Forgets the group and the last test, after a leave. */
    public void clear(long serverId) {
        FileSharesDb.update(DELETE, serverId);
    }
}
