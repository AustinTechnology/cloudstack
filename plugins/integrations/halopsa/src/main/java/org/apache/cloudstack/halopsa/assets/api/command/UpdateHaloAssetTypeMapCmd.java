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
package org.apache.cloudstack.halopsa.assets.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.halopsa.assets.HaloAssetService;
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetTypeMapResponse;

@APICommand(name = "updateHaloAssetTypeMap", description = "Sets the human-created HaloPSA asset type, its field mapping and the inactive status used for virtual machines.", responseObject = HaloAssetTypeMapResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateHaloAssetTypeMapCmd extends AssetListCmd {

    @Inject
    private HaloAssetService service;

    @Parameter(name = "assettypeid", type = CommandType.LONG, required = false, description = "Halo asset type id")
    private Long assetTypeId;

    @Parameter(name = "keyfieldid", type = CommandType.LONG, required = false, description = "Halo asset field id that holds the CloudStack VM uuid")
    private Long keyFieldId;

    @Parameter(name = "fieldmap", type = CommandType.STRING, required = false, description = "JSON object mapping CloudStack attributes (name, state, vcpu, ramgb, diskgb, disk.standardssd, nicips, ...) to Halo asset field ids", length = 4096)
    private String fieldMap;

    @Parameter(name = "inactivestatusid", type = CommandType.LONG, required = false, description = "Halo asset status id set on inactive assets")
    private Long inactiveStatusId;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Enable the asset sync for virtual machines")
    private Boolean enabled;

    @Override
    public void execute() {
        respond(java.util.Collections.singletonList(service.updateTypeMap(assetTypeId, keyFieldId, fieldMap, inactiveStatusId, enabled)));
    }
}
