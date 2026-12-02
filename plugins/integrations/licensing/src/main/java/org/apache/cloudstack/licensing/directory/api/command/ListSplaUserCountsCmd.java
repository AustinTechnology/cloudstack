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
package org.apache.cloudstack.licensing.directory.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.licensing.core.api.command.SplaListCmd;
import org.apache.cloudstack.licensing.directory.SplaDirectoryService;
import org.apache.cloudstack.licensing.directory.api.response.SplaUserCountResponse;

@APICommand(name = "listSplaUserCounts", description = "Lists the stored directory reads (counts and failures) per source and GMT day", responseObject = SplaUserCountResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListSplaUserCountsCmd extends SplaListCmd {

    @Inject
    private SplaDirectoryService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "Source ID")
    private String id;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain ID")
    private String domainId;

    @Parameter(name = "from", type = CommandType.STRING, required = false, description = "First GMT day, yyyy-MM-dd (default 31 days ago)")
    private String from;

    @Parameter(name = "to", type = CommandType.STRING, required = false, description = "Last GMT day (default today)")
    private String to;

    @Override
    public void execute() {
        respond(service.listCounts(id, domainId, from, to));
    }
}
