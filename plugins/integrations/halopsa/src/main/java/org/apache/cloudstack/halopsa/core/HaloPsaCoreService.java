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
package org.apache.cloudstack.halopsa.core;

import java.util.List;

import org.apache.cloudstack.halopsa.core.api.response.HaloClientResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloHistoryResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloMappingImportResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloMappingResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloOutboxResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloProviderResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloProviderTestResponse;
import org.apache.cloudstack.halopsa.core.api.response.HaloSyncStatusResponse;

import com.cloud.utils.component.PluggableService;

/** Core HaloPSA service: provider, Halo client cache, dated customer mapping, history, sync status and outbox views. */
public interface HaloPsaCoreService extends PluggableService {
    String EVENT_PROVIDER_ADD = "HALO.PROVIDER.ADD";
    String EVENT_PROVIDER_UPDATE = "HALO.PROVIDER.UPDATE";
    String EVENT_PROVIDER_DELETE = "HALO.PROVIDER.DELETE";
    String EVENT_MAPPING_CREATE = "HALO.MAPPING.CREATE";
    String EVENT_MAPPING_END = "HALO.MAPPING.END";
    String EVENT_MAPPING_VOID = "HALO.MAPPING.VOID";
    String EVENT_MAPPING_IMPORT = "HALO.MAPPING.IMPORT";
    String EVENT_SYNC_RUN = "HALO.SYNC.RUN";

    HaloProviderResponse addProvider(String name, String baseUrl, String authUrl, String tenant, String clientId, String clientSecret, String scope, Boolean enabled);

    HaloProviderResponse updateProvider(String id, String name, String baseUrl, String authUrl, String tenant, String clientId, String clientSecret, String scope, Boolean enabled);

    void deleteProvider(String id);

    List<HaloProviderResponse> listProviders(String id);

    /** With an id, tests the stored provider (optionally with overrides); without one, tests the explicit values (an unsaved provider). Reads only. */
    HaloProviderTestResponse testProvider(String id, String baseUrl, String authUrl, String tenant, String clientId, String clientSecret, String scope);

    List<HaloClientResponse> listClients(boolean refresh, Long id, String keyword);

    List<HaloMappingResponse> listMappings(String id, String domainId, Long haloClientId, String state);

    HaloMappingResponse createMapping(String domainId, String projectId, String resourceType, String resourceId, long haloClientId, String serviceClass, Boolean billable,
            Long haloSiteId, Long haloRecurringInvoiceId, String validFrom, String validTo, String note);

    HaloMappingResponse endMapping(String id, String endDate);

    HaloMappingResponse voidMapping(String id, String reason);

    HaloMappingImportResponse importMappings(String rowsJson, boolean dryRun);

    List<HaloHistoryResponse> listHistory(String resourceType, String resourceId, String feature);

    List<HaloSyncStatusResponse> listSyncStatus();

    List<HaloOutboxResponse> listOutbox(String feature, String state, String naturalKey, int limit);

    boolean runSync(String stream);
}
