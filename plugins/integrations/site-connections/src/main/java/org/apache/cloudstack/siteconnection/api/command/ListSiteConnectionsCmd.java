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

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseListCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.siteconnection.SiteConnectionService;
import org.apache.cloudstack.siteconnection.SiteConnectionVO;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionResponse;

import com.cloud.utils.Pair;

@APICommand(name = "listSiteConnections", description = "Lists customer site data connections (Internet, MPLS, L2) the caller may see", responseObject = SiteConnectionResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin, RoleType.User})
public class ListSiteConnectionsCmd extends BaseListCmd {

    @Inject
    private SiteConnectionService siteConnectionService;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of the connection")
    private String id;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Only connections owned by this domain")
    private String domainId;

    @Parameter(name = "unassigned", type = CommandType.BOOLEAN, required = false, description = "Only connections without a domain (administrators)")
    private Boolean unassigned;

    @Parameter(name = "type", type = CommandType.STRING, required = false, description = "INTERNET, MPLS or L2")
    private String type;

    @Parameter(name = "providerid", type = CommandType.STRING, required = false, description = "Only connections from this carrier account")
    private String providerId;

    @Override
    public void execute() {
        Pair<List<SiteConnectionVO>, Integer> res = siteConnectionService.listConnections(id, domainId, unassigned, type, providerId,
                getKeyword(), getStartIndex(), getPageSizeVal());
        List<SiteConnectionResponse> out = new ArrayList<>();
        for (SiteConnectionVO c : res.first()) {
            out.add(siteConnectionService.createResponse(c));
        }
        ListResponse<SiteConnectionResponse> r = new ListResponse<>();
        r.setResponses(out, res.second());
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
