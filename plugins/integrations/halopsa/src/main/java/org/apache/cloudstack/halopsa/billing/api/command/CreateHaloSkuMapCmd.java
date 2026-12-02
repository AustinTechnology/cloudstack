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

@APICommand(name = "createHaloSkuMap", description = "Maps a CloudStack meter to a Halo catalogue item. Changes what future billing runs compute.", responseObject = HaloSkuMapResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateHaloSkuMapCmd extends BaseCmd {

    @Inject
    private HaloBillingService service;

    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Name")
    private String name;

    @Parameter(name = "haloitemid", type = CommandType.LONG, required = true, description = "Halo catalogue item id")
    private Long haloItemId;

    @Parameter(name = "model", type = CommandType.STRING, required = true, description = "subscription (quantity at the last usage day, in advance), metered (average over the period) or priced (quantity and unit price from an external source; source EXTERNAL only). Source EXTERNAL takes priced or subscription (quantity only from the source, Halo keeps the price)")
    private String model;

    @Parameter(name = "source", type = CommandType.STRING, required = true, description = "VCPU, RAM_GB, VOLUME_GB, SPLA_VCPU, PUBLIC_IP, VPC, BACKUP_GB, VM_SNAPSHOT_GB, VOLUME_SNAPSHOT_GB, BANDWIDTH_GB, VM_COUNT or EXTERNAL (an external meter: priced, or quantity-only with model subscription)")
    private String source;

    @Parameter(name = "filter", type = CommandType.STRING, required = false, description = "Filter JSON: offeringUuids, hypervisors, excludeSourceNat; for EXTERNAL the meter, for example {\"meter\":\"voice.calls\"}", length = 2000)
    private String filter;

    @Parameter(name = "basis", type = CommandType.STRING, required = false, description = "allocated (default) or running")
    private String basis;

    @Parameter(name = "minpervm", type = CommandType.STRING, required = false, description = "Minimum quantity per VM (SPLA default 8)")
    private String minPerVm;

    @Parameter(name = "rounding", type = CommandType.STRING, required = false, description = "ceil (default) or round2")
    private String rounding;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Use the SKU in runs (default true)")
    private Boolean enabled;

    @Parameter(name = "validfrom", type = CommandType.STRING, required = false, description = "Start, yyyy-MM-dd (00:00 GMT); default now")
    private String validFrom;

    @Parameter(name = "validto", type = CommandType.STRING, required = false, description = "End (exclusive), yyyy-MM-dd; empty = open")
    private String validTo;

    @Override
    public void execute() {
        HaloSkuMapResponse r = service.createSkuMap(name, haloItemId, model, source, filter, basis, minPerVm, rounding, enabled, validFrom, validTo);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
