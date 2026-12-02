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
import org.apache.cloudstack.licensing.windows.api.response.SplaVmClassResponse;

@APICommand(name = "updateSplaVmClass", description = "Sets or clears the dated licensing OS class override of a VM; days already sampled in an open period are corrected", responseObject = SplaVmClassResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateSplaVmClassCmd extends BaseCmd {

    @Inject
    private LicensingWindowsService service;

    @Parameter(name = "vmid", type = CommandType.STRING, required = true, description = "VM ID")
    private String vmId;

    @Parameter(name = "osclass", type = CommandType.STRING, required = false, description = "windows_server, windows_desktop, linux or other; omit with clear=true")
    private String osClass;

    @Parameter(name = "clear", type = CommandType.BOOLEAN, required = false, description = "End the override from validfrom (default today); the ladder decides again")
    private Boolean clear;

    @Parameter(name = "reason", type = CommandType.STRING, required = false, description = "Why the class is overridden (required when setting)", length = 512)
    private String reason;

    @Parameter(name = "validfrom", type = CommandType.STRING, required = false, description = "First GMT day, yyyy-MM-dd, default today")
    private String validFrom;

    @Parameter(name = "validto", type = CommandType.STRING, required = false, description = "First GMT day the override no longer applies, default open-ended")
    private String validTo;

    @Override
    public void execute() {
        SplaVmClassResponse r = service.updateVmClass(vmId, osClass, clear != null && clear, reason, validFrom, validTo);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
