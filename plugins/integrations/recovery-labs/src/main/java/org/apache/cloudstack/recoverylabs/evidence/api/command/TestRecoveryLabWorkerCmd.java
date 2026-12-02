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
package org.apache.cloudstack.recoverylabs.evidence.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceService;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabWorkerResponse;

@APICommand(name = "testRecoveryLabWorker", description = "Connects to a lab worker with the pinned host key, checks the rl-worker.pyz hash and reports its tools", responseObject = RecoveryLabWorkerResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class TestRecoveryLabWorkerCmd extends BaseCmd {

    @Inject
    private EvidenceService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the worker")
    private String id;

    @Parameter(name = "pin", type = CommandType.BOOLEAN, required = false, description = "Pin the host key and the pyz hash the worker presents when none is pinned yet. Compare the fingerprints with the worker first")
    private Boolean pin;

    @Override
    public void execute() {
        RecoveryLabWorkerResponse r = service.testWorker(id, Boolean.TRUE.equals(pin));
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
