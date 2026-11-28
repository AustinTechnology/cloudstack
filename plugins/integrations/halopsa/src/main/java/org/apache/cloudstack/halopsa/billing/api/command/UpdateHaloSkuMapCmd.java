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
import org.apache.cloudstack.halopsa.billing.api.response.HaloSkuMapResponse;

@APICommand(name = "updateHaloSkuMap", description = "Updates a SKU map entry. The item, model and source cannot change while the SKU has open line claims.", responseObject = HaloSkuMapResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateHaloSkuMapCmd extends BaseCmd {

    @Inject
    private HaloBillingService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "SKU map id")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name")
    private String name;

    @Parameter(name = "haloitemid", type = CommandType.LONG, required = false, description = "Halo catalogue item id")
    private Long haloItemId;

    @Parameter(name = "filter", type = CommandType.STRING, required = false, description = "Filter JSON", length = 2000)
    private String filter;

    @Parameter(name = "basis", type = CommandType.STRING, required = false, description = "allocated or running")
    private String basis;

    @Parameter(name = "minpervm", type = CommandType.STRING, required = false, description = "Minimum quantity per VM")
    private String minPerVm;

    @Parameter(name = "rounding", type = CommandType.STRING, required = false, description = "ceil or round2")
    private String rounding;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Use the SKU in runs")
    private Boolean enabled;

    @Parameter(name = "validto", type = CommandType.STRING, required = false, description = "End (exclusive), yyyy-MM-dd")
    private String validTo;

    @Override
    public void execute() {
        HaloSkuMapResponse r = service.updateSkuMap(id, name, haloItemId, filter, basis, minPerVm, rounding, enabled, validTo);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
