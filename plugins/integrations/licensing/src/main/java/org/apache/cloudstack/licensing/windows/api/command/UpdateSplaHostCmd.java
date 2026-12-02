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
package org.apache.cloudstack.licensing.windows.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.licensing.windows.LicensingWindowsService;
import org.apache.cloudstack.licensing.windows.api.response.SplaHostResponse;

@APICommand(name = "updateSplaHost", description = "Sets the dated physical-core profile of a host (sockets, cores per socket, Windows edition); days already evaluated in an open period are evaluated again", responseObject = SplaHostResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateSplaHostCmd extends BaseCmd {

    @Inject
    private LicensingWindowsService service;

    @Parameter(name = "hostid", type = CommandType.STRING, required = true, description = "Host ID")
    private String hostId;

    @Parameter(name = "sockets", type = CommandType.INTEGER, required = true, description = "Physical sockets (processor packages)")
    private Integer sockets;

    @Parameter(name = "corespersocket", type = CommandType.INTEGER, required = true, description = "Physical cores per socket")
    private Integer coresPerSocket;

    @Parameter(name = "edition", type = CommandType.STRING, required = false, description = "Windows edition licensed on the host: none (default), std or dc")
    private String edition;

    @Parameter(name = "note", type = CommandType.STRING, required = false, description = "Note, for example where the cores were read", length = 512)
    private String note;

    @Parameter(name = "validfrom", type = CommandType.STRING, required = false, description = "First GMT day, yyyy-MM-dd, default today")
    private String validFrom;

    @Override
    public void execute() {
        SplaHostResponse r = service.updateHost(hostId, sockets, coresPerSocket, edition, note, validFrom);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
