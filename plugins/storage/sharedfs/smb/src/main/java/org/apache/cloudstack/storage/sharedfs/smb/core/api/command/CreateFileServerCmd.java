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
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.command.user.storage.sharedfs.CreateSharedFSCmd;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerService;
import org.apache.cloudstack.storage.sharedfs.smb.core.SmbGatewaySharedFSProvider;
import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerResponse;

/**
 * Creates a file server: the generic create parameters (inherited, so the dispatcher fills them) plus the SMB ones. The provider is fixed to
 * SMBGATEWAY. {@code filesystem} is inherited as a required parameter; it must name the file system of the flavour (btrfs for samba, ntfs for
 * windows) and is validated against it.
 */
@APICommand(name = "createFileServer", description = "Creates a managed SMB file server: a gateway VM with a data disk on the given network",
        responseObject = FileServerResponse.class, entityType = {SharedFS.class}, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin})
public class CreateFileServerCmd extends CreateSharedFSCmd {

    @Inject
    private FileServerService service;

    @Parameter(name = "flavor", type = CommandType.STRING, description = "Backend flavour: samba (default) or windows")
    private String flavor;

    @Parameter(name = "hostname", type = CommandType.STRING, required = true, description = "NetBIOS name of the server, at most 15 characters, unique in the account")
    private String hostname;

    @Parameter(name = "ipaddress", type = CommandType.STRING, description = "Fixed address. Required on L2 networks (configured on the server); optional elsewhere")
    private String ipAddress;

    @Parameter(name = "netmask", type = CommandType.STRING, description = "Netmask; required on L2 networks")
    private String netmask;

    @Parameter(name = "gateway", type = CommandType.STRING, description = "Gateway; required on L2 networks")
    private String gateway;

    @Parameter(name = "dnsservers", type = CommandType.STRING, required = true, description = "DNS servers, comma separated: the customer's domain controllers, 1 to 4")
    private String dnsServers;

    @Parameter(name = "allowedcidrs", type = CommandType.STRING, description = "Networks that may reach TCP 445, comma separated CIDRs; default is the attached network")
    private String allowedCidrs;

    public String getFlavor() {
        return flavor == null ? "samba" : flavor.toLowerCase();
    }

    public String getHostname() {
        return hostname;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public String getNetmask() {
        return netmask;
    }

    public String getGateway() {
        return gateway;
    }

    public String getDnsServers() {
        return dnsServers;
    }

    public String getAllowedCidrs() {
        return allowedCidrs;
    }

    @Override
    public String getSharedFSProviderName() {
        return SmbGatewaySharedFSProvider.NAME;
    }

    @Override
    public String getEventDescription() {
        return "Creating file server " + getName();
    }

    /** Validates everything before the shared filesystem row exists, so a refusal leaves nothing behind. */
    @Override
    public void create() {
        service.validateCreate(this);
        super.create();
        service.recordServer(getEntityId(), this);
    }

    @Override
    public void execute() {
        super.execute();
        FileServerResponse response = service.toResponse(getEntityId());
        response.setResponseName(getCommandName());
        setResponseObject(response);
    }
}
