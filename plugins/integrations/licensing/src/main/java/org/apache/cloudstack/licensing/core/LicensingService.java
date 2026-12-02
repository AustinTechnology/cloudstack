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
package org.apache.cloudstack.licensing.core;

import java.util.List;
import java.util.Map;

import org.apache.cloudstack.licensing.core.api.response.SplaAssignmentResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaHistoryResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaProductResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaRefreshResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaSeedResultResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaUsageResponse;

/** What the core API commands call. Commands carry fields by API name (lower case, no underscore); the manager validates and refuses what the engine could not apply. */
public interface LicensingService {
    List<SplaProductResponse> listProducts(String id, String productKey, String family, String inForceOn, boolean includeEnded);

    SplaProductResponse createProduct(String productKey, Map<String, String> spec, String validFrom);

    SplaProductResponse updateProduct(String id, Map<String, String> changes, String validFrom);

    SplaProductResponse retireProduct(String id, String validTo);

    List<SplaSeedResultResponse> importCatalogue(boolean dryRun);

    List<SplaAssignmentResponse> listAssignments(String productKey, String domainId, String vmId, String reason, String activeOn, boolean includeEnded);

    SplaAssignmentResponse createAssignment(Map<String, String> spec);

    SplaAssignmentResponse endAssignment(String id, String validTo);

    List<SplaUsageResponse> listUsage(String domainId, String productKey, String startDate, String endDate, String period, String basis);

    SplaRefreshResponse refreshUsage(String day);

    List<SplaHistoryResponse> listHistory(String resourceType, String resourceId);
}
