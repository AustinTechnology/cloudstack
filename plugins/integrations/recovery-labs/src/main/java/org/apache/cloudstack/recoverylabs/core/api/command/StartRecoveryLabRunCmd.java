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
import org.apache.cloudstack.recoverylabs.core.api.response.RecoveryLabRunResponse;

@APICommand(name = "startRecoveryLabRun", description = "Queues a run of a verification job. Admission decides when it starts. Needs a Root Admin, or a Domain Admin when recoverylabs.customer.run.enabled is true for the domain.", responseObject = RecoveryLabRunResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin})
public class StartRecoveryLabRunCmd extends BaseCmd {

    @Inject
    private RecoveryLabService service;

    @Parameter(name = "verificationjobid", type = CommandType.STRING, required = true, description = "ID of the verification job")
    private String verificationJobId;

    @Parameter(name = "dryrun", type = CommandType.BOOLEAN, required = false, description = "Plan and admit the run but restore nothing")
    private Boolean dryRun;

    @Parameter(name = "restorepointpolicy", type = CommandType.STRING, required = false, description = "Admin only: latest, latest_older_than:<hours> or fixed:<restore point id> for this run")
    private String restorePointPolicy;

    @Override
    public void execute() {
        RecoveryLabRunResponse r = service.startRun(verificationJobId, dryRun, restorePointPolicy);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
