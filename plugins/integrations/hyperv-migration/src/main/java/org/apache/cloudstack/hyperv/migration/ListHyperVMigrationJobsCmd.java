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
import org.apache.cloudstack.api.response.ListResponse;

@APICommand(name = "listHyperVMigrationJobs", description = "listHyperVMigrationJobs", responseObject = JobResponse.class, authorized = {RoleType.Admin},
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0")
public class ListHyperVMigrationJobsCmd extends BaseCmd {
    @Inject private JobCatalog service;
    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "Job UUID")
    private String id;
    @Parameter(name = "includearchived", type = CommandType.BOOLEAN, required = false, description = "Include archived jobs")
    private Boolean includearchived;
    @Override public long getEntityOwnerId() { return CallContext.current().getCallingAccount().getId(); }
    @Override public void execute() {
        ListResponse<JobResponse> result = new ListResponse<>();
        result.setResponses(service.list(id, Boolean.TRUE.equals(includearchived)));
        result.setResponseName(getCommandName());
        setResponseObject(result);
    }
}
