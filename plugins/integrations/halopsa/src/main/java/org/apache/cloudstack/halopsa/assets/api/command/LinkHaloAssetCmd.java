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
package org.apache.cloudstack.halopsa.assets.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SuccessResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.halopsa.assets.HaloAssetService;

@APICommand(name = "linkHaloAsset", description = "Links a virtual machine to an existing HaloPSA asset (adoption). The asset must belong to the client the VM is mapped to. Nothing is written to Halo until the next sync.", responseObject = org.apache.cloudstack.api.response.SuccessResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class LinkHaloAssetCmd extends BaseCmd {

    @Inject
    private HaloAssetService service;

    @Parameter(name = "resourceid", type = CommandType.STRING, required = true, description = "CloudStack virtual machine uuid")
    private String resourceId;

    @Parameter(name = "haloassetid", type = CommandType.LONG, required = true, description = "Halo asset id")
    private Long haloAssetId;

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public void execute() {
        SuccessResponse r = new SuccessResponse(getCommandName());
        service.link(resourceId, haloAssetId);
        r.setSuccess(true);
        setResponseObject(r);
    }
}
