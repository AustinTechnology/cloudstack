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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.DomainResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.unifios.api.response.UniFiOSControllerResponse;
import org.apache.cloudstack.unifios.core.UniFiOSService;

@APICommand(name = "createUniFiOSController", description = "Creates a hosted UniFi OS Server console. The owner password is stored encrypted until setup finishes and is never returned.", responseObject = UniFiOSControllerResponse.class, requestHasSensitiveInfo = true,
        responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class CreateUniFiOSControllerCmd extends BaseCmd {

    @Inject
    private UniFiOSService service;

    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Name of the controller; also its DNS label (3-32 characters)", length = 64)
    private String name;

    @Parameter(name = "account", type = CommandType.STRING, required = false, description = "Account that will own the controller (default: yours)", length = 64)
    private String account;

    @Parameter(name = "domainid", type = CommandType.UUID, entityType = DomainResponse.class, required = false, description = "Domain of that account")
    private Long domainId;

    @Parameter(name = "offeringid", type = CommandType.STRING, required = true, description = "ID of the size offering", length = 40)
    private String offeringId;

    @Parameter(name = "version", type = CommandType.STRING, required = false, description = "UniFi OS Server version (default: the recommended one)", length = 16)
    private String version;

    @Parameter(name = "ownerusername", type = CommandType.STRING, required = false, description = "User name of the console owner", length = 64)
    private String ownerUsername;

    @Parameter(name = "password", type = CommandType.STRING, required = false, description = "Password of the console owner (12 or more characters). Stored encrypted and never returned.", length = 128)
    private String password;

    @Parameter(name = "consolename", type = CommandType.STRING, required = false, description = "Display name of the console (default: the name)", length = 64)
    private String consoleName;

    @Parameter(name = "backupuploadid", type = CommandType.STRING, required = false, description = "ID of a completed backup upload to restore", length = 40)
    private String backupUploadId;

    public String getName() {
        return name;
    }

    public String getAccount() {
        return account;
    }

    public Long getDomainId() {
        return domainId;
    }

    public String getOfferingId() {
        return offeringId;
    }

    public String getVersion() {
        return version;
    }

    public String getOwnerUsername() {
        return ownerUsername;
    }

    public String getPassword() {
        return password;
    }

    public String getConsoleName() {
        return consoleName;
    }

    public String getBackupUploadId() {
        return backupUploadId;
    }

    @Override
    public void execute() {
        UniFiOSControllerResponse r = service.createController(name, account, domainId, offeringId, version, ownerUsername, password, consoleName, backupUploadId);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
