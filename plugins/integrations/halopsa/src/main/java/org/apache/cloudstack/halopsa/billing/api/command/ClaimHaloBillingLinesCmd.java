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
package org.apache.cloudstack.halopsa.billing.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.halopsa.billing.HaloBillingService;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingClaimResponse;

@APICommand(name = "claimHaloBillingLines", description = "Claims one Halo recurring-invoice line for a client and SKU, after reading it. Only claimed lines are ever written.", responseObject = HaloBillingClaimResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ClaimHaloBillingLinesCmd extends BaseCmd {

    @Inject
    private HaloBillingService service;

    @Parameter(name = "haloclientid", type = CommandType.LONG, required = true, description = "Halo client id")
    private Long haloClientId;

    @Parameter(name = "skumapid", type = CommandType.STRING, required = true, description = "SKU map id")
    private String skuMapId;

    @Parameter(name = "halorecurringinvoiceid", type = CommandType.LONG, required = true, description = "Halo recurring invoice id (negative in Halo)")
    private Long recurringInvoiceId;

    @Parameter(name = "halolineid", type = CommandType.LONG, required = true, description = "Halo recurring invoice line id")
    private Long lineId;

    @Override
    public void execute() {
        HaloBillingClaimResponse r = service.claim(haloClientId, skuMapId, recurringInvoiceId, lineId);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
