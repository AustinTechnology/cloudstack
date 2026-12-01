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
package org.apache.cloudstack.voice.core;

import java.util.Date;
import java.util.List;

import org.apache.cloudstack.voice.core.api.response.VoiceAssignmentImportResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceAssignmentResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceEventResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceJobResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceLimitResponse;
import org.apache.cloudstack.voice.core.api.response.VoicePbxResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceProviderResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceProviderTestResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceSecretResponse;
import org.apache.cloudstack.voice.core.api.response.VoiceSyncStatusResponse;

import com.cloud.utils.component.PluggableService;

public interface VoiceCoreService extends PluggableService {
    String EVENT_PROVIDER_ADD = "VOICE.PROVIDER.ADD";
    String EVENT_PROVIDER_UPDATE = "VOICE.PROVIDER.UPDATE";
    String EVENT_PROVIDER_DELETE = "VOICE.PROVIDER.DELETE";
    String EVENT_ASSIGN_CREATE = "VOICE.ASSIGN.CREATE";
    String EVENT_ASSIGN_END = "VOICE.ASSIGN.END";
    String EVENT_ASSIGN_VOID = "VOICE.ASSIGN.VOID";
    String EVENT_ASSIGN_IMPORT = "VOICE.ASSIGN.IMPORT";
    String EVENT_PBX_REGISTER = "VOICE.PBX.REGISTER";
    String EVENT_PBX_UPDATE = "VOICE.PBX.UPDATE";
    String EVENT_PBX_UNREGISTER = "VOICE.PBX.UNREGISTER";
    String EVENT_PBX_SECRET_REVEAL = "VOICE.PBX.SECRET.REVEAL";

    List<VoiceProviderResponse> listProviders(String id);

    VoiceProviderResponse addProvider(String name, String type, String accountRef, String netsipAccount, String baseUrl, String username, String password, Boolean enabled);

    VoiceProviderResponse updateProvider(String id, String name, String accountRef, String netsipAccount, String baseUrl, String username, String password, Boolean enabled);

    boolean deleteProvider(String id);

    VoiceProviderTestResponse testProvider(String id);

    List<VoiceAssignmentResponse> listAssignments(String subjectType, String domainId);

    VoiceAssignmentResponse createAssignment(String subjectType, String subjectKey, String providerId, String domainId, Boolean shared, Date validFrom, Boolean replace);

    boolean endAssignment(String id, Date at);

    boolean voidAssignment(String id, String reason);

    VoiceAssignmentImportResponse importAssignments(String json, Boolean dryRun);

    List<VoiceLimitResponse> listLimits(String domainId);

    List<VoiceEventResponse> listEvents(String resourceType, String resourceId);

    List<VoiceJobResponse> listJobs(String resourceType, String resourceId);

    boolean runSync(String stream);

    List<VoiceSyncStatusResponse> listSyncStatus();

    VoicePbxResponse registerPbx(String name, String kind, String vmId, String baseUrl, String tlsSha256, String apiClientId, String apiSecret, String domainId, String version, String adminUsername);

    VoicePbxResponse updatePbx(String id, String name, String baseUrl, String tlsSha256, String apiClientId, String apiSecret, String adminUsername);

    boolean unregisterPbx(String id);

    VoicePbxResponse testPbx(String id);

    VoiceSecretResponse revealPbxAdminPassword(String id);
}
