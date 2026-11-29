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
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingRunResponse;

@APICommand(name = "listHaloBillingRuns", description = "Lists billing runs", responseObject = HaloBillingRunResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListHaloBillingRunsCmd extends BillingListCmd {

    @Inject
    private HaloBillingService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "Run id")
    private String id;

    @Parameter(name = "period", type = CommandType.STRING, required = false, description = "Period yyyy-MM")
    private String period;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "Run state")
    private String state;

    @Override
    public void execute() {
        respond(service.listRuns(id, period, state));
    }
}
