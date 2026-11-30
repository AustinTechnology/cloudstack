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
package org.apache.cloudstack.voice.cdr;

import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.voice.cdr.api.response.VoiceBillingLineResponse;
import org.apache.cloudstack.voice.cdr.api.response.VoiceCdrReconcileResponse;
import org.apache.cloudstack.voice.cdr.api.response.VoiceCdrResponse;
import org.apache.cloudstack.voice.cdr.api.response.VoiceUsageResponse;

import com.cloud.utils.component.PluggableService;

/** The CDR lane's API (DESIGN 6.2, 6.7 to 6.9): call records, usage, the billing preview and the invoice reconciliation list. All reads except {@code accept}. */
public interface VoiceCdrService extends PluggableService {
    String EVENT_RECONCILE_ACCEPT = "VOICE.CDR.RECONCILE.ACCEPT";

    ListResponse<VoiceCdrResponse> listCdrs(String domainId, String startDate, String endDate, String keyword, String direction, String category, String trunk, Long startIndex,
            Long pageSize);

    ListResponse<VoiceCdrResponse> listUnattributed(String startDate, String endDate, Long startIndex, Long pageSize);

    ListResponse<VoiceUsageResponse> listUsage(String domainId, String startDate, String endDate, boolean byTrunk, Long startIndex, Long pageSize);

    ListResponse<VoiceBillingLineResponse> listBillingPreview(String domainId, String period);

    ListResponse<VoiceCdrReconcileResponse> listReconciliations(Long startIndex, Long pageSize);

    boolean acceptReconciliation(String id, String reason);
}
