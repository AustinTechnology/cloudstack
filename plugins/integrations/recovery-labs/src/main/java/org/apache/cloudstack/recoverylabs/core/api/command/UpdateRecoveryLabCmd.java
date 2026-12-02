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
package org.apache.cloudstack.recoverylabs.core.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.core.RecoveryLabService;
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabResponse;

@APICommand(name = "updateRecoveryLab", description = "Changes a lab", responseObject = RecoveryLabResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateRecoveryLabCmd extends BaseCmd {

    @Inject
    private RecoveryLabService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the lab")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the lab")
    private String name;

    @Parameter(name = "targetid", type = CommandType.STRING, required = false, description = "ID of the restore target (a Proxmox cluster or a KVM cluster, from the restore lane)")
    private String targetId;

    @Parameter(name = "networktemplate", type = CommandType.STRING, required = false, description = "isolated (default): one pool VLAN per run with no gateway")
    private String networkTemplate;

    @Parameter(name = "maxvms", type = CommandType.INTEGER, required = false, description = "Most VMs in one run (default 10)")
    private Integer maxVms;

    @Parameter(name = "maxvcpu", type = CommandType.INTEGER, required = false, description = "Most vCPU in one run (default 16)")
    private Integer maxVcpu;

    @Parameter(name = "maxramgb", type = CommandType.INTEGER, required = false, description = "Most RAM in GB in one run (default 64)")
    private Integer maxRamGb;

    @Parameter(name = "maxdiskgb", type = CommandType.INTEGER, required = false, description = "Most disk in GB in one run (default 2000)")
    private Integer maxDiskGb;

    @Parameter(name = "maxconcurrentruns", type = CommandType.INTEGER, required = false, description = "Runs this lab may run at once (default 1)")
    private Integer maxConcurrentRuns;

    @Parameter(name = "nodeaffinity", type = CommandType.STRING, required = false, description = "Pin a run\'s VMs to one node")
    private String nodeAffinity;

    @Parameter(name = "verifier", type = CommandType.STRING, required = false, length = 8192, description = "Verifier VM settings as JSON (cpu, ram, template)")
    private String verifier;

    @Override
    public void execute() {
        RecoveryLabService.LabParams p = new RecoveryLabService.LabParams();
        p.name = name;
        p.targetId = targetId;
        p.networkTemplate = networkTemplate;
        p.maxVms = maxVms;
        p.maxVcpu = maxVcpu;
        p.maxRamGb = maxRamGb;
        p.maxDiskGb = maxDiskGb;
        p.maxConcurrentRuns = maxConcurrentRuns;
        p.nodeAffinity = nodeAffinity;
        p.verifier = verifier;
        RecoveryLabResponse r = service.updateLab(id, p);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
