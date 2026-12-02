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

@APICommand(name = "testRecoveryLabTarget", description = "Checks a target: the token and its privileges, the pool and VMID range, staging and restore storage, the verifier template,"
        + " VLAN-aware bridges, the Veeam plug-in's view of the cluster and the backup jobs that could include the lab pool. Changes nothing.",
        responseObject = RecoveryLabTargetResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class TestRecoveryLabTargetCmd extends BaseCmd {

    @Inject
    private RecoveryLabRestoreService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the target")
    private String id;

    @Override
    public void execute() {
        RecoveryLabTargetResponse r = service.testTarget(id);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
