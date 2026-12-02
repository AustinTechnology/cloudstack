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
import org.apache.cloudstack.api.response.DomainResponse;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSControllerResponse;
import org.apache.cloudstack.unifios.core.UniFiOSService;

@APICommand(name = "listUniFiOSControllers", description = "Lists UniFi OS controllers you can see. The Deleted filter (state=retained) is for root admins.", responseObject = UniFiOSControllerResponse.class, requestHasSensitiveInfo = false,
        responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListUniFiOSControllersCmd extends BaseListCmd {

    @Inject
    private UniFiOSService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of the controller", length = 40)
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the controller", length = 64)
    private String name;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "Lifecycle state; retained (the Deleted filter) is for root admins", length = 24)
    private String state;

    @Parameter(name = "domainid", type = CommandType.UUID, entityType = DomainResponse.class, required = false, description = "List controllers of this domain")
    private Long domainId;

    @Parameter(name = "account", type = CommandType.STRING, required = false, description = "List controllers of this account", length = 64)
    private String account;

    @Parameter(name = "isrecursive", type = CommandType.BOOLEAN, required = false, description = "Include the subdomains of domainid")
    private Boolean recursive;

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getState() {
        return state;
    }

    public Long getDomainId() {
        return domainId;
    }

    public String getAccount() {
        return account;
    }

    public Boolean getRecursive() {
        return recursive;
    }

    @Override
    public void execute() {
        ListResponse<UniFiOSControllerResponse> r = service.listControllers(id, name, getKeyword(), state, domainId, account, Boolean.TRUE.equals(recursive), getStartIndex(), getPageSizeVal());
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
