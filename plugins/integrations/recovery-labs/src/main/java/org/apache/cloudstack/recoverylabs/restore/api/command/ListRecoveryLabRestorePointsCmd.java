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
package org.apache.cloudstack.recoverylabs.restore.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.recoverylabs.core.api.command.RlListCmd;
import org.apache.cloudstack.recoverylabs.restore.RecoveryLabRestoreService;
import org.apache.cloudstack.recoverylabs.restore.api.response.RecoveryLabRestorePointResponse;

@APICommand(name = "listRecoveryLabRestorePoints", description = "Lists the restore points of one backup object of a source, newest first, with their age",
        responseObject = RecoveryLabRestorePointResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListRecoveryLabRestorePointsCmd extends RlListCmd {

    @Inject
    private RecoveryLabRestoreService service;

    @Parameter(name = "sourceid", type = CommandType.STRING, required = true, description = "ID of the source")
    private String sourceId;

    @Parameter(name = "backupobjectid", type = CommandType.STRING, required = true, description = "ID of the backup object, from listRecoveryLabBackupObjects")
    private String backupObjectId;

    @Override
    public void execute() {
        respond(service.listRestorePoints(sourceId, backupObjectId));
    }
}
