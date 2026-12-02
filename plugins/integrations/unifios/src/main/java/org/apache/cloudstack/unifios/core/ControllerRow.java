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
package org.apache.cloudstack.unifios.core;

import java.time.Instant;

import org.apache.cloudstack.unifios.core.Db.Row;

/** One {@code uos_controller} row. The setup password is carried encrypted and only the setup job decrypts it. */
public final class ControllerRow {
    public long id;
    public String uuid;
    public String name;
    public long domainId;
    public long accountId;
    public long clusterId;
    public long offeringId;
    public String namespace;
    public String uosUuid;
    public String versionRequested;
    public String versionRunning;
    public String networkVersion;
    public String updateStatus;
    public String state;
    public String status;
    public String statusDetail;
    public Instant statusSince;
    public String setupMode;
    public String setupState;
    public String setupUsername;
    public String setupPasswordEnc;
    public String setupConsoleName;
    public Instant setupStarted;
    public Long backupUploadId;
    public int restoreProgress;
    public int stunPort;
    public Integer stunNodePort;
    public Long pfRuleId;
    public String nodeName;
    public boolean published;
    public Instant lastSeenConsole;
    public Instant created;
    public Long createdByUserId;
    public Instant runningSince;

    public static ControllerRow from(Row r) {
        ControllerRow c = new ControllerRow();
        c.id = r.lng("id", 0);
        c.uuid = r.str("uuid");
        c.name = r.str("name");
        c.domainId = r.lng("domain_id", 0);
        c.accountId = r.lng("account_id", 0);
        c.clusterId = r.lng("cluster_id", 0);
        c.offeringId = r.lng("offering_id", 0);
        c.namespace = r.str("namespace");
        c.uosUuid = r.str("uos_uuid");
        c.versionRequested = r.str("version_requested");
        c.versionRunning = r.str("version_running");
        c.networkVersion = r.str("network_version");
        c.updateStatus = r.str("update_status");
        c.state = r.str("state");
        c.status = r.str("status");
        c.statusDetail = r.str("status_detail");
        c.statusSince = r.instant("status_since");
        c.setupMode = r.str("setup_mode");
        c.setupState = r.str("setup_state");
        c.setupUsername = r.str("setup_username");
        c.setupPasswordEnc = r.str("setup_password_enc");
        c.setupConsoleName = r.str("setup_console_name");
        c.setupStarted = r.instant("setup_started");
        c.backupUploadId = r.lng("backup_upload_id");
        c.restoreProgress = r.integer("restore_progress", 0);
        c.stunPort = r.integer("stun_port", 0);
        Object np = r.get("stun_node_port");
        c.stunNodePort = np == null ? null : ((Number) np).intValue();
        c.pfRuleId = r.lng("pf_rule_id");
        c.nodeName = r.str("node_name");
        c.published = r.bool("published");
        c.lastSeenConsole = r.instant("last_seen_console");
        c.created = r.instant("created");
        c.createdByUserId = r.lng("created_by_user_id");
        c.runningSince = r.instant("running_since");
        return c;
    }
}
