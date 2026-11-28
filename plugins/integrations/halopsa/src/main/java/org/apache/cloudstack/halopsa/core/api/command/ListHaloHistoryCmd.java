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
import org.apache.cloudstack.halopsa.core.api.response.HaloHistoryResponse;

@APICommand(name = "listHaloHistory", description = "Lists the HaloPSA History of an object. Root admins may list everything; others only a virtual machine they own or administer.", responseObject = HaloHistoryResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListHaloHistoryCmd extends HaloListCmd {

    @Inject
    private HaloPsaCoreService service;

    @Parameter(name = "resourcetype", type = CommandType.STRING, required = false, description = "Object type, for example VirtualMachine, Domain or Mapping")
    private String resourceType;

    @Parameter(name = "resourceid", type = CommandType.STRING, required = false, description = "Object id")
    private String resourceId;

    @Parameter(name = "feature", type = CommandType.STRING, required = false, description = "Feature area")
    private String feature;

    @Override
    public void execute() {
        respond(service.listHistory(resourceType, resourceId, feature));
    }
}
