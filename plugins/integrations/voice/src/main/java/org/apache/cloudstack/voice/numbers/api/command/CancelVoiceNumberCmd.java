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
package org.apache.cloudstack.voice.numbers.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SuccessResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.numbers.VoiceNumbersService;

@APICommand(name = "cancelVoiceNumber", description = "Gives a number back to the carrier: irreversible", responseObject = SuccessResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CancelVoiceNumberCmd extends BaseCmd {

    @Inject
    private VoiceNumbersService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the number")
    private String id;

    @Parameter(name = "confirmation", type = CommandType.STRING, required = true, description = "The number again, typed by the administrator")
    private String confirmation;

    @Override
    public void execute() {
        String message = service.cancelNumber(id, confirmation);
        SuccessResponse r = new SuccessResponse(getCommandName());
        r.setSuccess(true);
        r.setDisplayText(message);
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
