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
package org.apache.cloudstack.storage.sharedfs.smb.core.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SharedFSResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerService;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerResponse;

@APICommand(name = "updateFileServer", description = "Changes the description, DNS servers or allowed networks of a file server. Hostname and address changes are not supported.",
        responseObject = FileServerResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class UpdateFileServerCmd extends BaseCmd {

    @Inject
    private FileServerService service;

    @Parameter(name = ApiConstants.ID, type = CommandType.UUID, entityType = SharedFSResponse.class, required = true, description = "ID of the file server")
    private Long id;

    @Parameter(name = ApiConstants.DESCRIPTION, type = CommandType.STRING, description = "New description")
    private String description;

    @Parameter(name = "dnsservers", type = CommandType.STRING, description = "DNS servers, comma separated (the customer's domain controllers), 1 to 4")
    private String dnsServers;

    @Parameter(name = "allowedcidrs", type = CommandType.STRING, description = "Networks that may reach TCP 445, comma separated CIDRs")
    private String allowedCidrs;

    public Long getId() {
        return id;
    }

    public String getDescription() {
        return description;
    }

    public String getDnsServers() {
        return dnsServers;
    }

    public String getAllowedCidrs() {
        return allowedCidrs;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    @Override
    public void execute() {
        FileServerResponse r = service.update(this);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
