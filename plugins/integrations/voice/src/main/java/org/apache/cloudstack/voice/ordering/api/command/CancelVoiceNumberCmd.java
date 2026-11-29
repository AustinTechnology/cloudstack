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
package org.apache.cloudstack.voice.ordering.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseAsyncCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.SuccessResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.ordering.OrderingService;

@APICommand(name = "cancelVoiceNumber", description = "IRREVERSIBLE. Gives a number back to the carrier. The number is typed to confirm.", responseObject = org.apache.cloudstack.api.response.SuccessResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CancelVoiceNumberCmd extends BaseAsyncCmd {

    @Inject
    private OrderingService service;

    @Parameter(name = "number", type = CommandType.STRING, required = true, description = "The number (E.164 without the plus) or range pattern")
    private String number;

    @Parameter(name = "confirmation", type = CommandType.STRING, required = true, description = "The number again, typed by the administrator")
    private String confirmation;

    @Parameter(name = "providerid", type = CommandType.STRING, required = false, description = "ID of the provider (default the first enabled)")
    private String providerid;

    @Override
    public String getEventType() {
        return OrderingService.EVENT_NUMBER_CANCEL;
    }

    @Override
    public String getEventDescription() {
        return "Cancelling a voice number";
    }

    @Override
    public void execute() {
        SuccessResponse r = new SuccessResponse(getCommandName());
        r.setDisplayText(service.cancelNumber(number, confirmation, providerid));
        r.setSuccess(true);
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
