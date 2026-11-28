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
import org.apache.cloudstack.halopsa.provisioning.api.response.HaloOrderCatalogResponse;

@APICommand(name = "createHaloOrderCatalogItem", description = "Maps a Halo catalogue item to what an order for it deploys. The offerings, template and zone are checked against CloudStack and any problem is returned as a warning.", responseObject = HaloOrderCatalogResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateHaloOrderCatalogItemCmd extends OrderActionCmd {

    @Inject
    private HaloProvisioningService service;

    @Parameter(name = "haloitemid", type = CommandType.LONG, required = true, description = "Halo catalogue item id")
    private Long haloItemId;

    @Parameter(name = "kind", type = CommandType.STRING, required = true, description = "vm, network, vpc, public_ip or volume (only vm and network are provisioned in v1)")
    private String kind;

    @Parameter(name = "zoneid", type = CommandType.STRING, required = false, description = "Zone uuid")
    private String zoneId;

    @Parameter(name = "serviceofferingid", type = CommandType.STRING, required = false, description = "Service offering uuid (kind vm)")
    private String serviceOfferingId;

    @Parameter(name = "diskofferingid", type = CommandType.STRING, required = false, description = "Default disk offering uuid")
    private String diskOfferingId;

    @Parameter(name = "templateid", type = CommandType.STRING, required = false, description = "Default template uuid")
    private String templateId;

    @Parameter(name = "networkofferingid", type = CommandType.STRING, required = false, description = "Network offering uuid (kind network)")
    private String networkOfferingId;

    @Parameter(name = "vpcofferingid", type = CommandType.STRING, required = false, description = "VPC offering uuid (kind vpc, not provisioned in v1)")
    private String vpcOfferingId;

    @Parameter(name = "defaults", type = CommandType.STRING, required = false, description = "Default key=value parameters as a JSON object, for example {\"vcpu\":\"2\"}", length = 2048)
    private String defaults;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Use the row for new orders")
    private Boolean enabled;

    @Override
    public void execute() {
        HaloOrderCatalogResponse r = service.createCatalogItem(haloItemId, kind, zoneId, serviceOfferingId, diskOfferingId, templateId, networkOfferingId, vpcOfferingId, defaults, enabled);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }
}
