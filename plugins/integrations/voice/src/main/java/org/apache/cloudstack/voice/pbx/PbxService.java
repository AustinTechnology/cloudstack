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
package org.apache.cloudstack.voice.pbx;

import java.util.List;

import org.apache.cloudstack.voice.pbx.api.response.VoiceAtaConfigResponse;
import org.apache.cloudstack.voice.pbx.api.response.VoicePbxExtensionResponse;
import org.apache.cloudstack.voice.pbx.api.response.VoicePbxInfoResponse;

import com.cloud.utils.component.PluggableService;

/** The PBX lane's API surface (DESIGN 5.2, 7). */
public interface PbxService extends PluggableService {
    String EVENT_PBX_SETUP = "VOICE.PBX.SETUP";
    String EVENT_PBX_CONFIGURE = "VOICE.PBX.CONFIGURE";
    String EVENT_ATA_CREATE = "VOICE.ATA.CREATE";
    String EVENT_WATCHDOG_STOP = "VOICE.PBX.WATCHDOG.STOP";

    List<VoicePbxInfoResponse> listPbxs(String id, String domainId);

    List<VoicePbxExtensionResponse> listExtensions(String pbxId);

    /**
     * Records the PBX row at once (so the watchdog covers the VM from its first boot) and starts the setup job on a background thread; returns with the
     * job id. Synchronous on purpose: the activation code stays in memory and never reaches CloudStack's async job table (D18).
     */
    VoicePbxInfoResponse setup(String vmId, String id, String name, String domainId, String activationCode, String adminEmail, String config, String ipAddress);

    /** Runs the configure steps inside the caller's async job and returns when they are done; throws the failure text. */
    VoicePbxInfoResponse configure(String id, String config);

    VoiceAtaConfigResponse createAtaConfig(String domainId, String trunkId, String offeringId, String alias, String numbers, String ipAuth);
}
