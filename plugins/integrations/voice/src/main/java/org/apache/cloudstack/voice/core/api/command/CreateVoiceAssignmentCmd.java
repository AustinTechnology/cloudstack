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

import java.util.Date;
import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.core.VoiceCoreService;
import org.apache.cloudstack.voice.core.api.response.VoiceAssignmentResponse;

@APICommand(name = "createVoiceAssignment", description = "Assigns a trunk, number, dialplan, call flow, emergency location or PBX to a domain from a date. It never overlaps an existing window; replace=true changes the domain.", responseObject = VoiceAssignmentResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateVoiceAssignmentCmd extends BaseCmd {

    @Inject
    private VoiceCoreService service;

    @Parameter(name = "subjecttype", type = CommandType.STRING, required = true, description = "trunk, did, dialplan, callflow, ipnd_location or pbx")
    private String subjectType;

    @Parameter(name = "subjectkey", type = CommandType.STRING, required = true, description = "SIP user, E.164 number or range pattern, dialplan id, PBX uuid")
    private String subjectKey;

    @Parameter(name = "providerid", type = CommandType.STRING, required = false, description = "ID of the provider")
    private String providerId;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "ID of the domain")
    private String domainId;

    @Parameter(name = "shared", type = CommandType.BOOLEAN, required = false, description = "Shared trunk: attribute outbound calls by the calling number")
    private Boolean shared;

    @Parameter(name = "validfrom", type = CommandType.DATE, required = false, description = "Start (default now)")
    private Date validFrom;

    @Parameter(name = "replace", type = CommandType.BOOLEAN, required = false,
            description = "Change domain: end the subject's current assignment at validfrom and start this one (the old row is kept as history)")
    private Boolean replace;

    @Override
    public void execute() {
        VoiceAssignmentResponse r = service.createAssignment(subjectType, subjectKey, providerId, domainId, shared, validFrom, replace);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
