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
import org.apache.cloudstack.licensing.windows.api.response.SplaHostResponse;

@APICommand(name = "listSplaHosts", description = "Lists hosts with their physical-core profile and the Windows Server VMs and host-core position of the latest closed day", responseObject = SplaHostResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListSplaHostsCmd extends SplaListCmd {

    @Inject
    private LicensingWindowsService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "Host ID")
    private String id;

    @Parameter(name = "unprofiled", type = CommandType.BOOLEAN, required = false, description = "Only hosts with no physical-core profile in force")
    private Boolean unprofiled;

    @Override
    public void execute() {
        respond(service.listHosts(id, getKeyword(), unprofiled != null && unprofiled));
    }
}
