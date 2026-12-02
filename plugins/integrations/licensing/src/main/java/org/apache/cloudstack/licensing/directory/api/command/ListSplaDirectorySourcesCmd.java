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
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectorySourceResponse;

@APICommand(name = "listSplaDirectorySources", description = "Lists directory sources: the Entra group that counts each domain's RDS and Office users, with the last read", responseObject = SplaDirectorySourceResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListSplaDirectorySourcesCmd extends SplaListCmd {

    @Inject
    private SplaDirectoryService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "Source ID")
    private String id;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain ID")
    private String domainId;

    @Parameter(name = "includeremoved", type = CommandType.BOOLEAN, required = false, description = "Include deleted sources")
    private Boolean includeRemoved;

    @Override
    public void execute() {
        respond(service.listSources(id, domainId, includeRemoved != null && includeRemoved));
    }
}
