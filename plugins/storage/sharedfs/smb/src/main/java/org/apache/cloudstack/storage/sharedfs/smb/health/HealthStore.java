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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesDb;

/** The health lane's own statements. It reads the core tables and writes nothing but {@code fileshare_server.health}. */
public class HealthStore {
    static final String LIVE_SERVERS = "SELECT fs.id, fs.uuid, fs.hostname, fs.health, fs.directory_state, fs.capacity_bytes, fs.used_bytes, fs.last_seen, "
            + "fs.last_status_json, sf.name, sf.vm_id, sf.state AS sf_state, d.name AS domain_name "
            + "FROM cloud.fileshare_server fs JOIN cloud.shared_filesystem sf ON sf.id = fs.sharedfs_id JOIN cloud.domain d ON d.id = sf.domain_id "
            + "WHERE fs.removed IS NULL AND sf.removed IS NULL ORDER BY fs.id";
    static final String MARK_DOWN = "UPDATE cloud.fileshare_server SET health = 'down' WHERE id = ? AND removed IS NULL";

    public List<HealthTarget> liveServers() {
        List<HealthTarget> out = new ArrayList<>();
        for (FileSharesDb.Row r : FileSharesDb.query(LIVE_SERVERS)) {
            out.add(HealthTarget.of(r));
        }
        return out;
    }

    /** Sets health to {@code down} and leaves everything else (last status, last seen, capacity) as the last good poll left it. */
    public void markDown(long id) {
        FileSharesDb.update(MARK_DOWN, id);
    }
}
