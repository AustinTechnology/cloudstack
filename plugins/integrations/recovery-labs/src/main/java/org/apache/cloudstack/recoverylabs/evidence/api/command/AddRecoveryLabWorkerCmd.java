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

@APICommand(name = "addRecoveryLabWorker", description = "Adds a lab worker. The plugin generates its SSH key; put the returned install line in the worker's authorized_keys.", responseObject = RecoveryLabWorkerResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class AddRecoveryLabWorkerCmd extends BaseCmd {

    @Inject
    private EvidenceService service;

    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Name of the worker")
    private String name;

    @Parameter(name = "host", type = CommandType.STRING, required = true, description = "Host name or address of the worker")
    private String host;

    @Parameter(name = "port", type = CommandType.INTEGER, required = false, description = "SSH port (default 22)")
    private Integer port;

    @Parameter(name = "sshuser", type = CommandType.STRING, required = false, description = "SSH user on the worker (default rlworker)")
    private String sshuser;

    @Parameter(name = "hostkey", type = CommandType.STRING, required = false, description = "The worker's SSH host key as printed by ssh-keyscan (algorithm and base64). Leave out and test the worker with pin to pin the key it presents", length = 2048)
    private String hostkey;

    @Parameter(name = "pyzsha256", type = CommandType.STRING, required = false, description = "SHA-256 of the rl-worker.pyz to allow (sha256sum of the file you built)", length = 128)
    private String pyzsha256;

    @Override
    public void execute() {
        RecoveryLabWorkerResponse r = service.addWorker(name, host, port, sshuser, hostkey, pyzsha256);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
