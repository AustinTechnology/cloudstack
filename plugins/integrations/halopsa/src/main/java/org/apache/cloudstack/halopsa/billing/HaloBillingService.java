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
package org.apache.cloudstack.halopsa.billing;

import java.util.List;

import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingClaimResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingDetailResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingLineResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingQuantityResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingRunResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloSkuMapResponse;

import com.cloud.utils.component.PluggableService;

/** What the billing commands call (DESIGN section 3.2, billing lane). Every method is for a root admin. */
public interface HaloBillingService extends PluggableService {
    String EVENT_SKU_CREATE = "HALO.SKU.CREATE";
    String EVENT_SKU_UPDATE = "HALO.SKU.UPDATE";
    String EVENT_SKU_DELETE = "HALO.SKU.DELETE";
    String EVENT_CLAIM = "HALO.BILLING.CLAIM";
    String EVENT_RELEASE = "HALO.BILLING.RELEASE";
    String EVENT_RUN_CREATE = "HALO.BILLING.RUN.CREATE";
    String EVENT_RUN_APPROVE = "HALO.BILLING.RUN.APPROVE";
    String EVENT_RUN_APPLY = "HALO.BILLING.RUN.APPLY";
    String EVENT_RUN_CANCEL = "HALO.BILLING.RUN.CANCEL";

    List<HaloSkuMapResponse> listSkuMaps(String id);

    HaloSkuMapResponse createSkuMap(String name, Long haloItemId, String model, String source, String filter, String basis, String minPerVm, String rounding, Boolean enabled,
            String validFrom, String validTo);

    HaloSkuMapResponse updateSkuMap(String id, String name, Long haloItemId, String filter, String basis, String minPerVm, String rounding, Boolean enabled, String validTo);

    HaloSkuMapResponse deleteSkuMap(String id);

    List<HaloBillingClaimResponse> listClaims(Long haloClientId, Boolean includeReleased);

    HaloBillingClaimResponse claim(Long haloClientId, String skuMapId, Long recurringInvoiceId, Long lineId);

    HaloBillingClaimResponse releaseClaim(String id);

    List<HaloBillingRunResponse> listRuns(String id, String period, String state);

    List<HaloBillingLineResponse> listLines(String runId, Long haloClientId, String state, String lineKind);

    List<HaloBillingDetailResponse> listDetail(String runId, Long haloClientId, String excludedReason, String usageDay);

    List<HaloBillingQuantityResponse> listQuantities(Long haloClientId, String period);

    HaloBillingRunResponse createRun(String period, String kind);

    HaloBillingRunResponse approveRun(String id);

    HaloBillingRunResponse applyRun(String id);

    HaloBillingRunResponse cancelRun(String id);
}
