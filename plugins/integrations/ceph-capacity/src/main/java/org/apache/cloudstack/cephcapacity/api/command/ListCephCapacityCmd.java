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
package org.apache.cloudstack.cephcapacity.api.command;

import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.ApiConstants;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.api.response.ZoneResponse;
import org.apache.cloudstack.cephcapacity.CephCapacityService;
import org.apache.cloudstack.cephcapacity.api.response.CephCapacityResponse;
import org.apache.cloudstack.context.CallContext;

@APICommand(name = "listCephCapacity", description = "Ceph raw capacity per device class with the raw space CloudStack has committed on it "
        + "(provisioned x replication or erasure-coding overhead), plus primary storage pools that are not on Ceph. Read-only.",
        responseObject = CephCapacityResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false,
        since = "4.23.0", authorized = {RoleType.Admin})
public class ListCephCapacityCmd extends BaseCmd {
    @Inject
    private CephCapacityService cephCapacityService;

    @Parameter(name = ApiConstants.ZONE_ID, type = CommandType.UUID, entityType = ZoneResponse.class,
            description = "Zone; all zones with Ceph mgr URLs configured when omitted")
    private Long zoneId;

    @Parameter(name = "refresh", type = CommandType.BOOLEAN,
            description = "Read Ceph now instead of using the figures from the last 5-minute collection")
    private Boolean refresh;

    public Long getZoneId() {
        return zoneId;
    }

    public boolean isRefresh() {
        return Boolean.TRUE.equals(refresh);
    }

    @Override
    public void execute() {
        List<CephCapacityResponse> items = cephCapacityService.listCephCapacity(zoneId, isRefresh());
        ListResponse<CephCapacityResponse> response = new ListResponse<>();
        response.setResponses(items, items.size());
        response.setResponseName(getCommandName());
        setResponseObject(response);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
