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

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesDb;

/** A row of {@code fileshare_share}: one SMB share of a file server (a btrfs subvolume on the data disk). */
public class FileShare {
    public static final String CREATING = "creating";
    public static final String READY = "ready";
    public static final String DELETING = "deleting";
    public static final String FAILED = "failed";

    public long id;
    public String uuid;
    public long serverId;
    public String name;
    public String path;
    public String description;
    public boolean abe = true;
    /** Null means no quota: the share can use the whole data disk. */
    public Long quotaBytes;
    public Acl acl = Acl.defaults();
    /** Raised whenever the root permission lists are supplied again; the agent re-applies the lists when it sees a new value. */
    public int aclGeneration = 1;
    public String state = CREATING;
    public Instant created;

    static FileShare of(FileSharesDb.Row r) {
        FileShare s = new FileShare();
        s.id = r.lng("id", 0);
        s.uuid = r.str("uuid");
        s.serverId = r.lng("server_id", 0);
        s.name = r.str("name");
        s.path = r.str("path");
        s.description = r.str("description");
        s.abe = r.bool("abe");
        s.quotaBytes = r.lng("quota_bytes");
        s.acl = Acl.fromJson(r.str("acl_json"));
        s.aclGeneration = r.integer("acl_generation", 1);
        s.state = r.str("state");
        s.created = r.instant("created");
        return s;
    }
}
