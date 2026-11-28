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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.api.Parameter;

@APICommand(name = "createHyperVMigrationJob", description = "createHyperVMigrationJob", responseObject = PlanResponse.class, authorized = {RoleType.Admin},
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0")
public class CreateHyperVMigrationJobCmd extends BaseCmd {
    @Inject private PlanCatalog service;
    @Parameter(name = "source", type = CommandType.STRING, required = true, description = "Saved source UUID")
    private String source;
    @Parameter(name = "nodeaccessid", type = CommandType.STRING, required = true, description = "Enrolled target access UUID")
    private String nodeaccessid;
    @Parameter(name = "hostid", type = CommandType.STRING, required = true, description = "Enrolled target host UUID")
    private String hostid;
    @Parameter(name="sourcevmguid", type=CommandType.STRING, required=true, description="Inventory VM GUID") private String vm;
    @Parameter(name="answers", type=CommandType.STRING, required=true, description="Wizard selections (no credentials)", sensitive=true) private String answers;
    @Parameter(name="dryrun", type=CommandType.BOOLEAN, required=true, description="Review only") private Boolean dryrun;
    @Parameter(name="digest", type=CommandType.STRING, description="Required digest from the dry run") private String digest;
    @Override public long getEntityOwnerId() { return CallContext.current().getCallingAccount().getId(); }
    @Override public void execute() {
        PlanResponse response=service.plan(source,vm,nodeaccessid,hostid,answers,dryrun,digest);
        response.setResponseName(getCommandName()); setResponseObject(response);
    }
}
