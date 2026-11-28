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
package org.apache.cloudstack.halopsa.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.halopsa.core.HaloPsaCoreService;
import org.apache.cloudstack.halopsa.core.api.response.HaloClientResponse;

@APICommand(name = "listHaloClients", description = "Lists the cached Halo clients (refresh=true re-reads them from Halo)", responseObject = HaloClientResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListHaloClientsCmd extends HaloListCmd {

    @Inject
    private HaloPsaCoreService service;

    @Parameter(name = "refresh", type = CommandType.BOOLEAN, required = false, description = "Re-read the clients from Halo first")
    private Boolean refresh;

    @Parameter(name = "haloclientid", type = CommandType.LONG, required = false, description = "Halo client id")
    private Long haloClientId;

    @Parameter(name = "keyword", type = CommandType.STRING, required = false, description = "Name contains")
    private String keyword;

    @Override
    public void execute() {
        respond(service.listClients(Boolean.TRUE.equals(refresh), haloClientId, keyword));
    }
}
