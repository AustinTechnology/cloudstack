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

/** A row of {@code fileshare_server}: the SMB detail of a file server. The framework owns the VM, the volume and the state. */
public class FileServer {
    public long id;
    public String uuid;
    public long sharedFsId;
    public String flavor;
    public String hostname;
    public String fqdn;
    public String ipMode = "dhcp";
    public String staticIp;
    public String netmask;
    public String gateway;
    public String dnsServers;
    public String allowedCidrs;
    public String realm;
    public String netbiosDomain;
    public String ou;
    public String directoryState = "not_joined";
    public String health = "unknown";
    public String agentVersion;
    public Long capacityBytes;
    public Long usedBytes;
    public String lastStatusJson;
    public Instant lastSeen;
    public Instant created;

    public boolean isStatic() {
        return "static".equals(ipMode);
    }

    static FileServer of(FileSharesDb.Row r) {
        FileServer s = new FileServer();
        s.id = r.lng("id", 0);
        s.uuid = r.str("uuid");
        s.sharedFsId = r.lng("sharedfs_id", 0);
        s.flavor = r.str("flavor");
        s.hostname = r.str("hostname");
        s.fqdn = r.str("fqdn");
        s.ipMode = r.str("ip_mode");
        s.staticIp = r.str("static_ip");
        s.netmask = r.str("netmask");
        s.gateway = r.str("gateway");
        s.dnsServers = r.str("dns_servers");
        s.allowedCidrs = r.str("allowed_cidrs");
        s.realm = r.str("realm");
        s.netbiosDomain = r.str("netbios_domain");
        s.ou = r.str("ou");
        s.directoryState = r.str("directory_state");
        s.health = r.str("health");
        s.agentVersion = r.str("agent_version");
        s.capacityBytes = r.lng("capacity_bytes");
        s.usedBytes = r.lng("used_bytes");
        s.lastStatusJson = r.str("last_status_json");
        s.lastSeen = r.instant("last_seen");
        s.created = r.instant("created");
        return s;
    }
}
