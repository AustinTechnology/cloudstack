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
package org.apache.cloudstack.halopsa.provisioning.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.halopsa.provisioning.HaloProvisioningService;
import org.apache.cloudstack.halopsa.provisioning.api.response.HaloOrderResponse;

@APICommand(name = "updateHaloOrderPlan", description = "Supplies what an order still needs (names, template, network, account) and re-plans it. Only before approval. expectedrevision must match the plan you read.", responseObject = HaloOrderResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateHaloOrderPlanCmd extends OrderActionCmd {

    @Inject
    private HaloProvisioningService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "Order id")
    private String id;

    @Parameter(name = "expectedrevision", type = CommandType.INTEGER, required = true, description = "The plan revision you read")
    private Integer expectedRevision;

    @Parameter(name = "overrides", type = CommandType.STRING, required = true, description = "JSON such as {\"domainname\":\"Acme\",\"lines\":{\"12\":{\"name\":\"web01\",\"template\":\"Ubuntu 24.04\"}}}", length = 4096)
    private String overrides;

    @Override
    public void execute() {
        HaloOrderResponse r = service.updatePlan(id, expectedRevision, overrides);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
