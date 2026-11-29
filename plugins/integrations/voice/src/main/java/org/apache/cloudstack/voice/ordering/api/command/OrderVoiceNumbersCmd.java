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
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.ordering.OrderingService;
import org.apache.cloudstack.voice.ordering.api.response.VoiceOrderResponse;

@APICommand(name = "orderVoiceNumbers", description = "BILLABLE. Orders the numbers of a quote, assigns them to its domain and routes them. The quote can be used once and for 15 minutes.", responseObject = VoiceOrderResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class OrderVoiceNumbersCmd extends BaseAsyncCmd {

    @Inject
    private OrderingService service;

    @Parameter(name = "quoteid", type = CommandType.STRING, required = true, description = "ID of the quote (listVoiceOrders)")
    private String quoteid;

    @Parameter(name = "confirmedprice", type = CommandType.STRING, required = true, description = "The monthly price the administrator confirmed; must equal the quote")
    private String confirmedprice;

    @Parameter(name = "routing", type = CommandType.STRING, required = false, length = 8192, description = "Destinations to apply to the new numbers, JSON (the Destination list); without it the numbers stay on the carrier default until finished")
    private String routing;

    @Override
    public String getEventType() {
        return OrderingService.EVENT_ORDER_SUBMIT;
    }

    @Override
    public String getEventDescription() {
        return "Ordering voice numbers";
    }

    @Override
    public void execute() {
        VoiceOrderResponse r = service.order(quoteid, confirmedprice, routing);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
