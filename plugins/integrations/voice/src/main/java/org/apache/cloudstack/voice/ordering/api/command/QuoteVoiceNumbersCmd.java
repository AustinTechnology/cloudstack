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
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.ordering.OrderingService;
import org.apache.cloudstack.voice.ordering.api.response.VoiceOrderResponse;

@APICommand(name = "quoteVoiceNumbers", description = "Asks the carrier for the price of new numbers. Free: nothing is ordered. Mobile numbers are not offered.", responseObject = VoiceOrderResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class QuoteVoiceNumbersCmd extends BaseCmd {

    @Inject
    private OrderingService service;

    @Parameter(name = "kind", type = CommandType.STRING, required = true, description = "geographic, 1300 or 1800")
    private String kind;

    @Parameter(name = "domainid", type = CommandType.STRING, required = true, description = "ID of the domain the numbers are for")
    private String domainid;

    @Parameter(name = "suburb", type = CommandType.STRING, required = false, description = "Exact suburb value from listVoiceSuburbs (geographic)")
    private String suburb;

    @Parameter(name = "locationid", type = CommandType.STRING, required = false, description = "Emergency location id from listVoiceOrderLocations (geographic)")
    private String locationid;

    @Parameter(name = "rangesize", type = CommandType.INTEGER, required = false, description = "1, 10 or 100 (geographic; default 1)")
    private Integer rangesize;

    @Parameter(name = "providerid", type = CommandType.STRING, required = false, description = "ID of the provider (default the first enabled)")
    private String providerid;

    @Override
    public void execute() {
        VoiceOrderResponse r = service.quote(kind, domainid, suburb, locationid, rangesize, providerid);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
