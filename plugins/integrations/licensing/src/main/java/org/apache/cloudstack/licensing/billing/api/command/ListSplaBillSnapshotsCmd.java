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
package org.apache.cloudstack.licensing.billing.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.licensing.billing.BillingService;
import org.apache.cloudstack.licensing.billing.api.response.SplaBillSnapshotResponse;
import org.apache.cloudstack.licensing.core.api.command.SplaListCmd;

@APICommand(name = "listSplaBillSnapshots", description = "The quantities Licensing supplied to HaloPSA billing, one row per period, domain and meter, with their state (previewed, applied, superseded)",
        responseObject = SplaBillSnapshotResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin})
public class ListSplaBillSnapshotsCmd extends SplaListCmd {

    @Inject
    private BillingService service;

    @Parameter(name = "period", type = CommandType.STRING, required = false, description = "Period key, for example halo:2026-12")
    private String period;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain ID")
    private String domainId;

    @Parameter(name = "state", type = CommandType.STRING, required = false, description = "previewed, applied or superseded")
    private String state;

    @Override
    public void execute() {
        respond(service.listSnapshots(period, domainId, state));
    }
}
