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
package org.apache.cloudstack.halopsa.assets;

import java.util.List;

import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetLinkResponse;
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetPlanResponse;
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetStatusResponse;
import org.apache.cloudstack.halopsa.assets.api.response.HaloAssetTypeMapResponse;

import com.cloud.utils.component.PluggableService;

/** Service behind the assets commands. */
public interface HaloAssetService extends PluggableService {
    String EVENT_SYNC = "HALO.ASSET.SYNC";
    String EVENT_LINK = "HALO.ASSET.LINK";
    String EVENT_UNLINK = "HALO.ASSET.UNLINK";
    String EVENT_TYPEMAP = "HALO.ASSET.TYPEMAP";

    List<HaloAssetLinkResponse> listLinks(String resourceId, String state, Long haloClientId);

    /** Plans only when {@code dryRun}; otherwise applies through the outbox (still subject to the write modes). */
    List<HaloAssetPlanResponse> sync(String resourceId, boolean dryRun);

    void link(String resourceId, long haloAssetId);

    void unlink(String linkId);

    HaloAssetTypeMapResponse getTypeMap();

    HaloAssetTypeMapResponse updateTypeMap(Long assetTypeId, Long keyFieldId, String fieldMap, Long inactiveStatusId, Boolean enabled);

    HaloAssetStatusResponse status();
}
