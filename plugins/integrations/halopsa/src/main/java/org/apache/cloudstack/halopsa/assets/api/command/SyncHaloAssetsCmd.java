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
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetPlanResponse;

@APICommand(name = "syncHaloAssets", description = "Plans (dryrun=true, the default) or applies the CloudStack to HaloPSA asset sync for one virtual machine or all. Applying respects the HaloPSA write modes. Returns every create, update and inactivate it would make or made.", responseObject = HaloAssetPlanResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class SyncHaloAssetsCmd extends AssetListCmd {

    @Inject
    private HaloAssetService service;

    @Parameter(name = "resourceid", type = CommandType.STRING, required = false, description = "CloudStack virtual machine uuid; omit for all")
    private String resourceId;

    @Parameter(name = "dryrun", type = CommandType.BOOLEAN, required = false, description = "true (default) only plans; false applies the plan through the outbox")
    private Boolean dryRun;

    @Override
    public void execute() {
        respond(service.sync(resourceId, dryRun == null || dryRun));
    }
}
