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
package org.apache.cloudstack.voice.cdr.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.cdr.VoiceCdrService;
import org.apache.cloudstack.voice.cdr.api.response.VoiceCdrResponse;
import org.apache.cloudstack.voice.core.api.command.VoiceListCmd;

@APICommand(name = "listVoiceCdrs", description = "Call records of a domain and its children for a date range of at most 31 AWST days (500 rows a page)", responseObject = VoiceCdrResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListVoiceCdrsCmd extends VoiceListCmd {

    @Inject
    private VoiceCdrService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain (default the caller's; Root Admin default all)")
    private String domainId;

    @Parameter(name = "startdate", type = CommandType.STRING, required = false, description = "First AWST day, yyyy-MM-dd (default 7 days ago)")
    private String startDate;

    @Parameter(name = "enddate", type = CommandType.STRING, required = false, description = "Last AWST day, yyyy-MM-dd (default today; at most 31 days from the start)")
    private String endDate;

    @Parameter(name = "direction", type = CommandType.STRING, required = false, description = "inbound or outbound")
    private String direction;

    @Parameter(name = "category", type = CommandType.STRING, required = false, description = "Rate category")
    private String category;

    @Parameter(name = "trunk", type = CommandType.STRING, required = false, description = "Trunk SIP user")
    private String trunk;

    @Override
    public void execute() {
        setResponseObject(service.listCdrs(domainId, startDate, endDate, getKeyword(), direction, category, trunk, getStartIndex(), getPageSizeVal()));
    }
}
