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

import java.time.Instant;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesDb;

/** One live file server with what the poller and the metrics need to know about it (a read-only view, not the core's {@code FileServer}). */
public class HealthTarget {
    public long id;
    public String uuid;
    public String hostname;
    public String name;
    public String domainName;
    public Long vmId;
    /** State of the gateway's shared filesystem ({@code Ready}, {@code Stopped}, ...). */
    public String sharedFsState;
    public String health;
    public String directoryState;
    public Long capacityBytes;
    public Long usedBytes;
    public Instant lastSeen;
    public String lastStatusJson;

    /** The gateway VM is expected to answer: the shared filesystem is Ready and has a VM. */
    public boolean polled() {
        return "Ready".equals(sharedFsState) && vmId != null;
    }

    static HealthTarget of(FileSharesDb.Row r) {
        HealthTarget t = new HealthTarget();
        t.id = r.lng("id", 0);
        t.uuid = r.str("uuid");
        t.hostname = r.str("hostname");
        t.name = r.str("name");
        t.domainName = r.str("domain_name");
        t.vmId = r.lng("vm_id");
        t.sharedFsState = r.str("sf_state");
        t.health = r.str("health");
        t.directoryState = r.str("directory_state");
        t.capacityBytes = r.lng("capacity_bytes");
        t.usedBytes = r.lng("used_bytes");
        t.lastSeen = r.instant("last_seen");
        t.lastStatusJson = r.str("last_status_json");
        return t;
    }
}
