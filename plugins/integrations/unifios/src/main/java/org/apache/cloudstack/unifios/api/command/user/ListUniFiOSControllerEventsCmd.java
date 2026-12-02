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
package org.apache.cloudstack.unifios.api.command.user;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseListCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSControllerEventResponse;
import org.apache.cloudstack.unifios.core.UniFiOSService;

@APICommand(name = "listUniFiOSControllerEvents", description = "The History of a UniFi OS controller, newest first", responseObject = UniFiOSControllerEventResponse.class, requestHasSensitiveInfo = false,
        responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListUniFiOSControllerEventsCmd extends BaseListCmd {

    @Inject
    private UniFiOSService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the controller", length = 40)
    private String id;

    public String getId() {
        return id;
    }

    @Override
    public void execute() {
        ListResponse<UniFiOSControllerEventResponse> r = service.listEvents(id, getStartIndex(), getPageSizeVal());
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
