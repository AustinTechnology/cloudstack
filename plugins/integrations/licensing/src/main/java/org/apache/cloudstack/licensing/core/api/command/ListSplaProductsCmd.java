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
package org.apache.cloudstack.licensing.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.licensing.core.LicensingService;
import org.apache.cloudstack.licensing.core.api.response.SplaProductResponse;

@APICommand(name = "listSplaProducts", description = "Lists licence products and their versions", responseObject = SplaProductResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListSplaProductsCmd extends SplaListCmd {

    @Inject
    private LicensingService service;

    @Parameter(name = "id", type = CommandType.STRING, required = false, description = "ID of one product version")
    private String id;

    @Parameter(name = "productkey", type = CommandType.STRING, required = false, description = "Product key")
    private String productKey;

    @Parameter(name = "family", type = CommandType.STRING, required = false, description = "Family")
    private String family;

    @Parameter(name = "inforceon", type = CommandType.STRING, required = false, description = "Only versions in force on this GMT day")
    private String inForceOn;

    @Parameter(name = "includeended", type = CommandType.BOOLEAN, required = false, description = "Include ended versions")
    private Boolean includeEnded;

    @Override
    public void execute() {
        respond(service.listProducts(id, productKey, family, inForceOn, includeEnded != null && includeEnded));
    }
}
