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
package org.apache.cloudstack.api.command.user.vpn;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.RemoteAccessVpnResponse;
import org.apache.cloudstack.api.response.VpnUsersResponse;
import org.apache.cloudstack.api.response.WireGuardConfigResponse;
import org.apache.cloudstack.context.CallContext;

import com.cloud.network.VpnUser;

@APICommand(name = "getVpnUserConfig", description = "Returns the WireGuard client configuration of a VPN user, without the private key",
        responseObject = WireGuardConfigResponse.class, entityType = {VpnUser.class}, since = "4.23.0",
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false)
public class GetVpnUserConfigCmd extends BaseCmd {

    @Parameter(name = ApiConstants.ID, type = CommandType.UUID, entityType = VpnUsersResponse.class, required = true,
            description = "The VPN user")
    private Long id;

    @Parameter(name = ApiConstants.REMOTE_ACCESS_VPN_ID, type = CommandType.UUID, entityType = RemoteAccessVpnResponse.class,
            description = "The WireGuard remote access VPN. Needed only when the account has more than one.")
    private Long remoteAccessVpnId;

    public Long getId() {
        return id;
    }

    public Long getRemoteAccessVpnId() {
        return remoteAccessVpnId;
    }

    @Override
    public long getEntityOwnerId() {
        VpnUser user = _entityMgr.findById(VpnUser.class, id);
        return user != null ? user.getAccountId() : CallContext.current().getCallingAccount().getId();
    }

    @Override
    public void execute() {
        VpnUser user = _entityMgr.findById(VpnUser.class, id);
        String config = _ravService.getWireGuardClientConfig(id, remoteAccessVpnId);
        WireGuardConfigResponse response = new WireGuardConfigResponse(user.getUsername(), config);
        response.setResponseName(getCommandName());
        setResponseObject(response);
    }
}
