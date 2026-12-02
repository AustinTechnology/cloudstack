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
package org.apache.cloudstack.unifios.core;

import java.util.List;

import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSClusterResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSControllerEventResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSControllerResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSNameCheckResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSOfferingResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSReleaseResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSUploadResponse;

import com.cloud.utils.component.PluggableService;

/** The API surface of the UniFi OS plugin (commands 1-18 of DESIGN 10.2). Role and ownership checks are made inside, from the call context. */
public interface UniFiOSService extends PluggableService {

    // ---- controllers
    ListResponse<UniFiOSControllerResponse> listControllers(String uuid, String name, String keyword, String state, Long domainId, String accountName, boolean recursive,
            Long startIndex, Long pageSize);

    UniFiOSNameCheckResponse checkName(String name);

    UniFiOSControllerResponse createController(String name, String accountName, Long domainId, String offeringUuid, String version, String ownerUsername, String password,
            String consoleName, String backupUploadUuid);

    UniFiOSControllerResponse restartController(String uuid);

    void deleteController(String uuid, String confirmName);

    UniFiOSControllerResponse restoreController(String uuid);

    void purgeController(String uuid, String confirmName);

    ListResponse<UniFiOSControllerEventResponse> listEvents(String controllerUuid, Long startIndex, Long pageSize);

    // ---- offerings and releases
    List<UniFiOSOfferingResponse> listOfferings(String uuid);

    UniFiOSOfferingResponse createOffering(String name, String displayText, String meterKey, int ramLimitMb, Integer ramRequestMb, int cpuLimitMilli, Integer cpuRequestMilli,
            int volumeGb, String priceMonthlyEx, Integer sortKey, Boolean active, String domainUuids);

    UniFiOSOfferingResponse updateOffering(String uuid, String name, String displayText, String meterKey, Integer ramLimitMb, Integer ramRequestMb, Integer cpuLimitMilli,
            Integer cpuRequestMilli, Integer volumeGb, String priceMonthlyEx, Integer sortKey, Boolean active, String domainUuids);

    void deleteOffering(String uuid);

    List<UniFiOSReleaseResponse> listReleases();

    // ---- backup upload
    UniFiOSUploadResponse uploadBackup(String uploadUuid, String filename, Long size, String sha256, Integer idx, String chunk, boolean last);

    // ---- clusters
    UniFiOSClusterResponse registerCluster(String name, String kubernetesClusterUuid, Long ingressIpId, int stunPortStart, int stunPortEnd);

    List<UniFiOSClusterResponse> listClusters(String uuid);

    UniFiOSClusterResponse updateCluster(String uuid, String name, String placement, Boolean rebootstrap, Integer stunPortEnd);

    void deleteCluster(String uuid);
}
