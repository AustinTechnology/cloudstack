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
package org.apache.cloudstack.voice.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.core.VoiceCoreService;
import org.apache.cloudstack.voice.core.api.response.VoiceAssignmentImportResponse;

@APICommand(name = "importVoiceAssignments", description = "Imports reviewed assignments from JSON ([{subject_type, subject_key, domain, shared, valid_from, offering, status}]). dryrun=true is the default and returns the would-create, conflict and unknown-domain lists.", responseObject = VoiceAssignmentImportResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ImportVoiceAssignmentsCmd extends BaseCmd {

    @Inject
    private VoiceCoreService service;

    @Parameter(name = "json", type = CommandType.STRING, required = true, description = "The rows as a JSON array (send as POST)", length = 1000000)
    private String json;

    @Parameter(name = "dryrun", type = CommandType.BOOLEAN, required = false, description = "Default true: write nothing")
    private Boolean dryRun;

    @Override
    public void execute() {
        VoiceAssignmentImportResponse r = service.importAssignments(json, dryRun);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
