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
package org.apache.cloudstack.unifios.api.command.admin;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.unifios.api.response.UniFiOSOfferingResponse;
import org.apache.cloudstack.unifios.core.UniFiOSService;

@APICommand(name = "updateUniFiOSControllerOffering", description = "Updates a UniFi OS controller size. Sizes, meter key and price are locked once a controller uses it: copy the offering instead.", responseObject = UniFiOSOfferingResponse.class, requestHasSensitiveInfo = false,
        responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin})
public class UpdateUniFiOSControllerOfferingCmd extends BaseCmd {

    @Inject
    private UniFiOSService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the offering", length = 40)
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Name of the size", length = 64)
    private String name;

    @Parameter(name = "displaytext", type = CommandType.STRING, required = false, description = "Description", length = 255)
    private String displayText;

    @Parameter(name = "meterkey", type = CommandType.STRING, required = false, description = "Billing meter key (a-z, 0-9)", length = 32)
    private String meterKey;

    @Parameter(name = "ramlimit", type = CommandType.INTEGER, required = false, description = "RAM limit in MiB")
    private Integer ramLimit;

    @Parameter(name = "ramrequest", type = CommandType.INTEGER, required = false, description = "RAM request in MiB")
    private Integer ramRequest;

    @Parameter(name = "cpulimit", type = CommandType.INTEGER, required = false, description = "CPU limit in millicores")
    private Integer cpuLimit;

    @Parameter(name = "cpurequest", type = CommandType.INTEGER, required = false, description = "CPU request in millicores")
    private Integer cpuRequest;

    @Parameter(name = "volumegb", type = CommandType.INTEGER, required = false, description = "Data volume in GiB")
    private Integer volumeGb;

    @Parameter(name = "pricemonthlyex", type = CommandType.STRING, required = false, description = "Monthly price in AUD ex GST", length = 20)
    private String priceMonthlyEx;

    @Parameter(name = "sortkey", type = CommandType.INTEGER, required = false, description = "Sort order")
    private Integer sortKey;

    @Parameter(name = "active", type = CommandType.BOOLEAN, required = false, description = "Whether it can be chosen")
    private Boolean active;

    @Parameter(name = "domainids", type = CommandType.STRING, required = false, description = "Comma separated domain IDs it is restricted to (empty: all domains)", length = 4096)
    private String domainIds;

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDisplayText() {
        return displayText;
    }

    public String getMeterKey() {
        return meterKey;
    }

    public Integer getRamLimit() {
        return ramLimit;
    }

    public Integer getRamRequest() {
        return ramRequest;
    }

    public Integer getCpuLimit() {
        return cpuLimit;
    }

    public Integer getCpuRequest() {
        return cpuRequest;
    }

    public Integer getVolumeGb() {
        return volumeGb;
    }

    public String getPriceMonthlyEx() {
        return priceMonthlyEx;
    }

    public Integer getSortKey() {
        return sortKey;
    }

    public Boolean getActive() {
        return active;
    }

    public String getDomainIds() {
        return domainIds;
    }

    @Override
    public void execute() {
        UniFiOSOfferingResponse r = service.updateOffering(id, name, displayText, meterKey, ramLimit, ramRequest, cpuLimit, cpuRequest, volumeGb, priceMonthlyEx, sortKey, active, domainIds);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
