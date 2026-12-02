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
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceStoreResponse;

@APICommand(name = "testRecoveryLabEvidenceStore", description = "Tests the saved evidence store: bucket reachable, keys accepted and a write, read and delete of a probe object. With settingsonly it returns the saved settings without connecting.", responseObject = RecoveryLabEvidenceStoreResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class TestRecoveryLabEvidenceStoreCmd extends BaseCmd {

    @Inject
    private EvidenceService service;

    @Parameter(name = "settingsonly", type = CommandType.BOOLEAN, required = false, description = "Return the saved settings without testing")
    private Boolean settingsonly;

    @Override
    public void execute() {
        RecoveryLabEvidenceStoreResponse r = service.testStore(Boolean.TRUE.equals(settingsonly));
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
