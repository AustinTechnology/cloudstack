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
package org.apache.cloudstack.unifios.api.command.admin;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.unifios.api.response.UniFiOSClusterResponse;
import org.apache.cloudstack.unifios.core.UniFiOSService;

@APICommand(name = "updateUniFiOSCluster", description = "Updates a UniFi OS cluster: placement, name, a larger STUN range, or rebootstrap=true to rotate the ServiceAccount token", responseObject = UniFiOSClusterResponse.class, requestHasSensitiveInfo = false,
        responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin})
public class UpdateUniFiOSClusterCmd extends BaseCmd {

    @Inject
    private UniFiOSService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the registration", length = 40)
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "New name", length = 64)
    private String name;

    @Parameter(name = "placement", type = CommandType.STRING, required = false, description = "enabled or disabled", length = 16)
    private String placement;

    @Parameter(name = "rebootstrap", type = CommandType.BOOLEAN, required = false, description = "Rotate the ServiceAccount token from the current CKS login")
    private Boolean rebootstrap;

    @Parameter(name = "stunportend", type = CommandType.INTEGER, required = false, description = "A higher last STUN port")
    private Integer stunPortEnd;

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getPlacement() {
        return placement;
    }

    public Boolean getRebootstrap() {
        return rebootstrap;
    }

    public Integer getStunPortEnd() {
        return stunPortEnd;
    }

    @Override
    public void execute() {
        UniFiOSClusterResponse r = service.updateCluster(id, name, placement, rebootstrap, stunPortEnd);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
