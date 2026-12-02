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
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.recoverylabs.core.api.command.RlListCmd;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceService;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceResponse;

@APICommand(name = "listRecoveryLabEvidence", description = "Lists the stored evidence of a run: screenshots, file proofs and the manifest, with their hashes", responseObject = RecoveryLabEvidenceResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListRecoveryLabEvidenceCmd extends RlListCmd {

    @Inject
    private EvidenceService service;

    @Parameter(name = "runid", type = CommandType.STRING, required = false, description = "ID of the run")
    private String runid;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of one evidence item")
    private String id;

    @Parameter(name = "vmname", type = CommandType.STRING, required = false, description = "Only the evidence of this VM")
    private String vmname;

    @Override
    public void execute() {
        respond(service.listEvidence(runid, id, vmname));
    }
}
