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
package org.apache.cloudstack.voice.rating.api.command;

import java.util.List;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.rating.VoiceRatingManager;
import org.apache.cloudstack.voice.rating.api.response.VoiceOfferingResponse;

@APICommand(name = "updateVoiceOffering", description = "Edits a Voice offering. Once a trunk uses it only name, display text, state and domains can change", responseObject = VoiceOfferingResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateVoiceOfferingCmd extends BaseCmd {

    @Inject
    private VoiceRatingManager service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the offering")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the offering")
    private String name;

    @Parameter(name = "displaytext", type = CommandType.STRING, required = false, description = "Display text")
    private String displayText;

    @Parameter(name = "trunktype", type = CommandType.STRING, required = false, description = "sip, teams_dr or teams_oc (default sip, or the source offering's)")
    private String trunkType;

    @Parameter(name = "plantype", type = CommandType.STRING, required = false, description = "payg, unlimited or allowance")
    private String planType;

    @Parameter(name = "plancategories", type = CommandType.STRING, required = false, description = "Categories the plan covers, comma separated (national,mobile,13,1300,1800,operator,international)")
    private String planCategories;

    @Parameter(name = "allowanceminutes", type = CommandType.INTEGER, required = false, description = "Minutes per trunk per Halo period (allowance plans)")
    private Integer allowanceMinutes;

    @Parameter(name = "domainids", type = CommandType.LIST, collectionType = CommandType.STRING, required = false, description = "Restrict to these domains and their children; none = public")
    private List<String> domainIds;

    @Parameter(name = "rates", type = CommandType.STRING, required = false, description = "JSON array of {category, mode, flagfall, inbound, outbound, markup}, one per category", length = 100000)
    private String rates;

    @Parameter(name = "didprices", type = CommandType.STRING, required = false, description = "JSON object of DID type to monthly price ex GST", length = 10000)
    private String didPrices;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "active or inactive")
    private String state;

    @Parameter(name = "cleardomains", type = CommandType.BOOLEAN, required = false, description = "Remove the domain restriction (the offering becomes available to every domain)")
    private Boolean clearDomains;

    @Override
    public void execute() {
        List<String> domains = Boolean.TRUE.equals(clearDomains) ? new java.util.ArrayList<String>() : domainIds;
        VoiceOfferingResponse r = service.updateOffering(id, name, displayText, state, trunkType, planType, planCategories, allowanceMinutes, domains, rates, didPrices);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
