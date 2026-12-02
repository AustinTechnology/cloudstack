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
import org.apache.cloudstack.licensing.core.api.response.SplaHistoryResponse;

@APICommand(name = "listSplaHistory", description = "The History of a licensing resource", responseObject = SplaHistoryResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListSplaHistoryCmd extends SplaListCmd {

    @Inject
    private LicensingService service;

    @Parameter(name = "resourcetype", type = CommandType.STRING, required = true, description = "product, assignment, usage, vmclass, host and so on")
    private String resourceType;

    @Parameter(name = "resourceid", type = CommandType.STRING, required = true, description = "Resource ID")
    private String resourceId;

    @Override
    public void execute() {
        respond(service.listHistory(resourceType, resourceId));
    }
}
