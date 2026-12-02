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
package org.apache.cloudstack.licensing.windows.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.licensing.core.api.command.SplaListCmd;
import org.apache.cloudstack.licensing.windows.LicensingWindowsService;
import org.apache.cloudstack.licensing.windows.api.response.SplaVmResponse;

@APICommand(name = "listSplaVms", description = "Lists VMs with their licensing OS class, core count, counted products and exemptions; a Domain Admin or User sees their own domain when the customer view is on", responseObject = SplaVmResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListSplaVmsCmd extends SplaListCmd {

    @Inject
    private LicensingWindowsService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "VM ID")
    private String id;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain ID")
    private String domainId;

    @Parameter(name = "osclass", type = CommandType.STRING, required = false, description = "Only VMs of this class: windows_server, windows_desktop, linux, other or unknown")
    private String osClass;

    @Override
    public void execute() {
        respond(service.listVms(id, domainId, osClass, getKeyword()));
    }
}
