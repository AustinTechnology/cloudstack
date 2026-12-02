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
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabJobResponse;

@APICommand(name = "updateRecoveryLabJob", description = "Changes a verification job. Giving vms replaces the whole VM list. The owning domain cannot change.", responseObject = RecoveryLabJobResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateRecoveryLabJobCmd extends BaseCmd {

    @Inject
    private RecoveryLabService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the verification job")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the verification job")
    private String name;

    @Parameter(name = "sourceid", type = CommandType.STRING, required = false, description = "ID of the source")
    private String sourceId;

    @Parameter(name = "labid", type = CommandType.STRING, required = false, description = "ID of the lab")
    private String labId;

    @Parameter(name = "haloclientid", type = CommandType.LONG, required = false, description = "Halo client id (default: the domain\'s single Halo client, if the HaloPSA mapping has exactly one)")
    private Long haloClientId;

    @Parameter(name = "restorepointpolicy", type = CommandType.STRING, required = false, description = "latest (default) or latest_older_than:<hours>")
    private String restorePointPolicy;

    @Parameter(name = "maxrpagehours", type = CommandType.INTEGER, required = false, description = "A VM whose newest restore point is older fails as a stale backup (default 48)")
    private Integer maxRpAgeHours;

    @Parameter(name = "failurepolicy", type = CommandType.STRING, required = false, description = "stop_dependents (default) or continue")
    private String failurePolicy;

    @Parameter(name = "halonotes", type = CommandType.STRING, required = false, description = "off, on_failure (default) or always")
    private String haloNotes;

    @Parameter(name = "retentiondays", type = CommandType.INTEGER, required = false, description = "Evidence retention override in days")
    private Integer retentionDays;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "Enabled (default) or Disabled")
    private String state;

    @Parameter(name = "vms", type = CommandType.STRING, required = false, length = 65535, description = "JSON array of the VMs: name, backupobjectref, bootgroup, required, noagent, testip, boottimeout, hwprofile, checks, evidence")
    private String vms;

    @Override
    public void execute() {
        RecoveryLabService.JobParams p = new RecoveryLabService.JobParams();
        p.name = name;
        p.sourceId = sourceId;
        p.labId = labId;
        p.haloClientId = haloClientId;
        p.restorePointPolicy = restorePointPolicy;
        p.maxRpAgeHours = maxRpAgeHours;
        p.failurePolicy = failurePolicy;
        p.haloNotes = haloNotes;
        p.retentionDays = retentionDays;
        p.state = state;
        p.vms = vms;
        RecoveryLabJobResponse r = service.updateJob(id, p);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
