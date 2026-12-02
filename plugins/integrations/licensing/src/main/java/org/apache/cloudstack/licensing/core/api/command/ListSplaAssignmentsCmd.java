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
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.licensing.core.LicensingService;
import org.apache.cloudstack.licensing.core.api.response.SplaAssignmentResponse;

@APICommand(name = "listSplaAssignments", description = "Lists licence assignments; a Domain Admin or User sees their own domain when the customer view is on", responseObject = SplaAssignmentResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListSplaAssignmentsCmd extends SplaListCmd {

    @Inject
    private LicensingService service;

    @Parameter(name = "productkey", type = CommandType.STRING, required = false, description = "Product key")
    private String productKey;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain ID")
    private String domainId;

    @Parameter(name = "vmid", type = CommandType.STRING, required = false, description = "VM ID")
    private String vmId;

    @Parameter(name = "reason", type = CommandType.STRING, required = false, description = "Reason")
    private String reason;

    @Parameter(name = "activeon", type = CommandType.STRING, required = false, description = "Only rows applying on this GMT day")
    private String activeOn;

    @Parameter(name = "includeended", type = CommandType.BOOLEAN, required = false, description = "Include ended rows")
    private Boolean includeEnded;

    @Override
    public void execute() {
        respond(service.listAssignments(productKey, domainId, vmId, reason, activeOn, includeEnded != null && includeEnded));
    }
}
