// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.api.Parameter;

@APICommand(name = "decideHyperVMigrationJob", description = "decideHyperVMigrationJob", responseObject = JobResponse.class, authorized = {RoleType.Admin},
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0")
public class DecideHyperVMigrationJobCmd extends BaseAsyncCmd {
    @Inject private JobCatalog service;
    @Parameter(name = "job", type = CommandType.STRING, required = true, description = "CloudStack migration job UUID")
    private String job;
    @Parameter(name = "decision", type = CommandType.STRING, required = true, description = "Decision currently advertised by the job")
    private String decision;
    @Parameter(name = "answer", type = CommandType.STRING, required = true, description = "Explicit yes or no")
    private String answer;
    @Parameter(name = "expectedrevision", type = CommandType.LONG, required = true, description = "Engine revision")
    private Long expectedrevision;
    @Parameter(name = "payload", type = CommandType.STRING, length = 2048, description = "Adapter choice for ip_restore only, as JSON with slot and source_guid. Every other decision takes no payload")
    private String payload;
    @Override public long getEntityOwnerId() { return CallContext.current().getCallingAccount().getId(); }
    @Override public String getEventType() { return "HYPERV.MIGRATION.DECISION"; }
    @Override public String getEventDescription() { return "Answering a migration decision"; }
    @Override public void execute() {
        JobResponse result = service.decide(job, decision, answer, expectedrevision, payload);
        result.setResponseName(getCommandName());
        setResponseObject(result);
    }
}
