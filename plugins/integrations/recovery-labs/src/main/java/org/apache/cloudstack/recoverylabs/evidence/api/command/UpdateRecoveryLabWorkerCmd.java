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
package org.apache.cloudstack.recoverylabs.evidence.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceService;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabWorkerResponse;

@APICommand(name = "updateRecoveryLabWorker", description = "Changes a lab worker. A change to the address, user, host key, pyz hash or key sets the worker back to Pending until it is tested.", responseObject = RecoveryLabWorkerResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateRecoveryLabWorkerCmd extends BaseCmd {

    @Inject
    private EvidenceService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the worker")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the worker")
    private String name;

    @Parameter(name = "host", type = CommandType.STRING, required = false, description = "Host name or address of the worker")
    private String host;

    @Parameter(name = "port", type = CommandType.INTEGER, required = false, description = "SSH port")
    private Integer port;

    @Parameter(name = "sshuser", type = CommandType.STRING, required = false, description = "SSH user on the worker")
    private String sshuser;

    @Parameter(name = "hostkey", type = CommandType.STRING, required = false, description = "The worker's SSH host key (algorithm and base64)", length = 2048)
    private String hostkey;

    @Parameter(name = "pyzsha256", type = CommandType.STRING, required = false, description = "SHA-256 of the rl-worker.pyz to allow", length = 128)
    private String pyzsha256;

    @Parameter(name = "rotatekey", type = CommandType.BOOLEAN, required = false, description = "Generate a new SSH key; put the new install line on the worker")
    private Boolean rotatekey;

    @Override
    public void execute() {
        RecoveryLabWorkerResponse r = service.updateWorker(id, name, host, port, sshuser, hostkey, pyzsha256, Boolean.TRUE.equals(rotatekey));
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
