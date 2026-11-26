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
package org.apache.cloudstack.siteconnection.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.siteconnection.SiteConnectionService;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionProviderResponse;

@APICommand(name = "addSiteConnectionProvider", description = "Registers a carrier account (for example an Aussie Broadband Carbon login) whose services appear as site connections", responseObject = SiteConnectionProviderResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class AddSiteConnectionProviderCmd extends BaseCmd {

    @Inject
    private SiteConnectionService siteConnectionService;

    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Name of the carrier account")
    private String name;

    @Parameter(name = "providertype", type = CommandType.STRING, required = true, description = "Carrier type: carbon")
    private String providerType;

    @Parameter(name = "url", type = CommandType.STRING, required = false, description = "API base URL; defaults to the carrier public API")
    private String url;

    @Parameter(name = "username", type = CommandType.STRING, required = true, description = "API username")
    private String username;

    @Parameter(name = "password", type = CommandType.STRING, required = true, description = "API password")
    private String password;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Whether to sync it (default true)")
    private Boolean enabled;

    @Override
    public void execute() {
        setResponseObject(withName(siteConnectionService.createProviderResponse(
                siteConnectionService.addProvider(name, providerType, url, username, password, enabled))));
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    private SiteConnectionProviderResponse withName(SiteConnectionProviderResponse r) {
        r.setResponseName(getCommandName());
        return r;
    }
}
