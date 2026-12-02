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
package org.apache.cloudstack.recoverylabs.restore.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.restore.RecoveryLabRestoreService;
import org.apache.cloudstack.recoverylabs.restore.api.response.RecoveryLabTargetResponse;

@APICommand(name = "updateRecoveryLabTarget", description = "Changes a target. Leave the token secret out to keep the stored one.", responseObject = RecoveryLabTargetResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateRecoveryLabTargetCmd extends BaseCmd {

    @Inject
    private RecoveryLabRestoreService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the target")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the target")
    private String name;

    @Parameter(name = "kind", type = CommandType.STRING, required = false, description = "proxmox (default) or kvm (phase 1c, not usable yet)")
    private String kind;

    @Parameter(name = "clusterid", type = CommandType.STRING, required = false, description = "ID of the CloudStack cluster this target stands for")
    private String clusterId;

    @Parameter(name = "pveapi", type = CommandType.STRING, required = false, description = "Proxmox API address, for example https://p3-hv03.example:8006")
    private String pveApi;

    @Parameter(name = "tokenid", type = CommandType.STRING, required = false, description = "Lab API token id, user@realm!tokenname")
    private String tokenId;

    @Parameter(name = "tokensecret", type = CommandType.STRING, required = false, description = "Lab API token secret (stored encrypted, never returned)")
    private String tokenSecret;

    @Parameter(name = "validatessl", type = CommandType.BOOLEAN, required = false, description = "Validate the Proxmox certificate (default false: the nodes use their own certificates)")
    private Boolean validateSsl;

    @Parameter(name = "pool", type = CommandType.STRING, required = false, description = "Proxmox pool that holds lab VMs (default recoverylabs)")
    private String pool;

    @Parameter(name = "vmidmin", type = CommandType.INTEGER, required = false, description = "First VMID of the lab range (default 990000)")
    private Integer vmidMin;

    @Parameter(name = "vmidmax", type = CommandType.INTEGER, required = false, description = "Last VMID of the lab range (default 990999)")
    private Integer vmidMax;

    @Parameter(name = "tag", type = CommandType.STRING, required = false, description = "Proxmox tag that marks lab VMs (default recoverylabs)")
    private String tag;

    @Parameter(name = "bridge", type = CommandType.STRING, required = false, description = "Node bridge that carries the lab VLANs, VLAN-aware (default vmbr0)")
    private String bridge;

    @Parameter(name = "stagingstorage", type = CommandType.STRING, required = false, description = "Directory or NFS storage Instant Recovery runs its disks from (default veeam-restore)")
    private String stagingStorage;

    @Parameter(name = "restorestorage", type = CommandType.STRING, required = false, description = "Storage a full restore writes to. Use a hard-disk tier, never the SSD EC22 pool")
    private String restoreStorage;

    @Parameter(name = "verifiertemplate", type = CommandType.STRING, required = false, description = "VMID of the rl-verifier template")
    private String verifierTemplate;

    @Parameter(name = "workerid", type = CommandType.STRING, required = false,
            description = "ID (UUID) of the lab worker that serves this target, as listRecoveryLabWorkers returns it; blank clears it")
    private String workerId;

    @Parameter(name = "maxconcurrentruns", type = CommandType.INTEGER, required = false, description = "Runs the target may take at once (default 2)")
    private Integer maxConcurrentRuns;

    @Override
    public void execute() {
        RecoveryLabRestoreService.TargetParams p = new RecoveryLabRestoreService.TargetParams();
        p.name = name;
        p.kind = kind;
        p.clusterId = clusterId;
        p.pveApi = pveApi;
        p.tokenId = tokenId;
        p.tokenSecret = tokenSecret;
        p.validateSsl = validateSsl;
        p.pool = pool;
        p.vmidMin = vmidMin;
        p.vmidMax = vmidMax;
        p.tag = tag;
        p.bridge = bridge;
        p.stagingStorage = stagingStorage;
        p.restoreStorage = restoreStorage;
        p.verifierTemplate = verifierTemplate;
        p.workerId = workerId;
        p.maxConcurrentRuns = maxConcurrentRuns;
        RecoveryLabTargetResponse r = service.updateTarget(id, p);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
