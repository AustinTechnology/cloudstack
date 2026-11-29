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
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.halopsa.billing.HaloBillingService;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingDetailResponse;

@APICommand(name = "listHaloBillingDetail", description = "Lists the per-resource, per-day detail of a billing run (billed and excluded usage)", responseObject = HaloBillingDetailResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListHaloBillingDetailCmd extends BillingListCmd {

    @Inject
    private HaloBillingService service;

    @Parameter(name = "runid", type = CommandType.STRING, required = true, description = "Run id")
    private String runId;

    @Parameter(name = "haloclientid", type = CommandType.LONG, required = false, description = "Halo client id")
    private Long haloClientId;

    @Parameter(name = "excludedreason", type = CommandType.STRING, required = false, description = "Only rows excluded for this reason (unmapped, class:internal, class:managed-service, not-billable); \"any\" = every excluded row")
    private String excludedReason;

    @Parameter(name = "usageday", type = CommandType.STRING, required = false, description = "GMT usage day yyyy-MM-dd")
    private String usageDay;

    @Override
    public void execute() {
        respond(service.listDetail(runId, haloClientId, excludedReason, usageDay));
    }
}
