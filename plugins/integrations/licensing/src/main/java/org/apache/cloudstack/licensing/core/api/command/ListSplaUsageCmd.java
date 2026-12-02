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
package org.apache.cloudstack.licensing.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.licensing.core.LicensingService;
import org.apache.cloudstack.licensing.core.api.response.SplaUsageResponse;

@APICommand(name = "listSplaUsage", description = "Daily counts per domain and product, or a period total through the shared period function (period=halo:YYYY-MM with basis report or bill); read only, no snapshot", responseObject = SplaUsageResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListSplaUsageCmd extends SplaListCmd {

    @Inject
    private LicensingService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain ID")
    private String domainId;

    @Parameter(name = "productkey", type = CommandType.STRING, required = false, description = "Product key")
    private String productKey;

    @Parameter(name = "startdate", type = CommandType.STRING, required = false, description = "First GMT day (daily rows), default 30 days back")
    private String startDate;

    @Parameter(name = "enddate", type = CommandType.STRING, required = false, description = "Last GMT day (daily rows), default today")
    private String endDate;

    @Parameter(name = "period", type = CommandType.STRING, required = false, description = "Period key, for example halo:2026-12")
    private String period;

    @Parameter(name = "basis", type = CommandType.STRING, required = false, description = "report (default) or bill (root admin only), with period")
    private String basis;

    @Override
    public void execute() {
        respond(service.listUsage(domainId, productKey, startDate, endDate, period, basis));
    }
}
