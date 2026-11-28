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
package org.apache.cloudstack.halopsa.provisioning;

import java.util.List;

import org.apache.cloudstack.halopsa.provisioning.api.response.HaloOrderCatalogResponse;
import org.apache.cloudstack.halopsa.provisioning.api.response.HaloOrderResponse;

import com.cloud.utils.component.PluggableService;

/** Service behind the provisioning commands (DESIGN 3.2). */
public interface HaloProvisioningService extends PluggableService {
    String EVENT_CATALOG_CREATE = "HALO.ORDERCATALOG.CREATE";
    String EVENT_CATALOG_UPDATE = "HALO.ORDERCATALOG.UPDATE";
    String EVENT_CATALOG_DELETE = "HALO.ORDERCATALOG.DELETE";

    List<HaloOrderCatalogResponse> listCatalog(String id);

    HaloOrderCatalogResponse createCatalogItem(long haloItemId, String kind, String zoneId, String serviceOfferingId, String diskOfferingId, String templateId, String networkOfferingId,
            String vpcOfferingId, String defaults, Boolean enabled);

    HaloOrderCatalogResponse updateCatalogItem(String id, String kind, String zoneId, String serviceOfferingId, String diskOfferingId, String templateId, String networkOfferingId,
            String vpcOfferingId, String defaults, Boolean enabled);

    void deleteCatalogItem(String id);

    List<HaloOrderResponse> listOrders(String id, String state, Long haloSalesOrderId, Long haloClientId);

    HaloOrderResponse updatePlan(String id, int expectedRevision, String overrides);

    HaloOrderResponse approve(String id, Integer expectedRevision, boolean validateOnly);

    HaloOrderResponse retryStep(String id, String stepId);

    HaloOrderResponse rollback(String id);

    HaloOrderResponse cancel(String id);
}
