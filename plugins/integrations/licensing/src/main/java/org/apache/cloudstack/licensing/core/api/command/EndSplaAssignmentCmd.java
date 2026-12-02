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
package org.apache.cloudstack.licensing.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.licensing.core.LicensingService;
import org.apache.cloudstack.licensing.core.api.response.SplaAssignmentResponse;

@APICommand(name = "endSplaAssignment", description = "Ends an assignment from a GMT day (default tomorrow); one that has not started is withdrawn", responseObject = SplaAssignmentResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class EndSplaAssignmentCmd extends BaseCmd {

    @Inject
    private LicensingService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the assignment")
    private String id;

    @Parameter(name = "validto", type = CommandType.STRING, required = false, description = "First GMT day it no longer applies, yyyy-MM-dd")
    private String validTo;

    @Override
    public void execute() {
        SplaAssignmentResponse r = service.endAssignment(id, validTo);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
