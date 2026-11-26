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
package org.apache.cloudstack.siteconnection.api.command;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.siteconnection.SiteConnectionService;
import org.apache.cloudstack.siteconnection.SiteConnectionStore;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionUsageResponse;

@APICommand(name = "listSiteConnectionUsage", description = "Lists daily data usage of a connection as reported by the carrier", responseObject = SiteConnectionUsageResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.ResourceAdmin, RoleType.DomainAdmin, RoleType.User})
public class ListSiteConnectionUsageCmd extends BaseCmd {

    @Inject
    private SiteConnectionService siteConnectionService;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the connection")
    private String id;

    @Parameter(name = "startdate", type = CommandType.DATE, required = false, description = "From (default: 31 days ago)")
    private Date startDate;

    @Parameter(name = "enddate", type = CommandType.DATE, required = false, description = "To (default: today)")
    private Date endDate;

    @Override
    public void execute() {
        List<SiteConnectionUsageResponse> out = new ArrayList<>();
        for (SiteConnectionStore.Usage x : siteConnectionService.listUsage(id, startDate, endDate)) {
            out.add(toResponse(x));
        }
        ListResponse<SiteConnectionUsageResponse> r = new ListResponse<>();
        r.setResponses(out, out.size());
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }

    private static SiteConnectionUsageResponse toResponse(SiteConnectionStore.Usage u) {
        SiteConnectionUsageResponse r = new SiteConnectionUsageResponse();
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd");
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        r.setDay(f.format(u.day));
        r.setDownload(u.download);
        r.setUpload(u.upload);
        return r;
    }
}
