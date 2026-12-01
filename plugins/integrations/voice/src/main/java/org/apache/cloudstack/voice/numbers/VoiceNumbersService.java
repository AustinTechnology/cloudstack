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
package org.apache.cloudstack.voice.numbers;

import java.util.List;

import org.apache.cloudstack.voice.numbers.api.command.EmergencyLocationSpecCmd;
import org.apache.cloudstack.voice.numbers.api.response.VoiceCallFlowResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceDialplanResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceEmergencyAddressResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceEmergencyLocationResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceNumberResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceTrunkResponse;
import org.apache.cloudstack.voice.numbers.api.response.VoiceTrunkSecretResponse;

import com.cloud.utils.component.PluggableService;

/**
 * The numbers lane's API (DESIGN 5.2). The commands that delete or cancel return the dry-run notice (null when the write was sent), so the API
 * can say that nothing happened.
 */
public interface VoiceNumbersService extends PluggableService {
    String EVENT_TRUNK_CREATE = "VOICE.TRUNK.CREATE";
    String EVENT_TRUNK_UPDATE = "VOICE.TRUNK.UPDATE";
    String EVENT_TRUNK_ROTATE = "VOICE.TRUNK.ROTATE";
    String EVENT_TRUNK_REVEAL = "VOICE.TRUNK.SECRET.REVEAL";
    String EVENT_TRUNK_DELETE = "VOICE.TRUNK.DELETE";
    String EVENT_TEAMS_DR_ADD = "VOICE.TEAMS.DR.ADD";
    String EVENT_TEAMS_DR_CHANNELS = "VOICE.TEAMS.DR.CHANNELS";
    String EVENT_TEAMS_DR_CANCEL = "VOICE.TEAMS.DR.CANCEL";
    String EVENT_TEAMS_OC_ADD = "VOICE.TEAMS.OC.ADD";
    String EVENT_NUMBER_ROUTE = "VOICE.NUMBER.ROUTE";
    String EVENT_NUMBER_UPDATE = "VOICE.NUMBER.UPDATE";
    String EVENT_NUMBER_IPND = "VOICE.NUMBER.IPND";
    String EVENT_NUMBER_CANCEL = "VOICE.NUMBER.CANCEL";
    String EVENT_DIALPLAN_CREATE = "VOICE.DIALPLAN.CREATE";
    String EVENT_DIALPLAN_UPDATE = "VOICE.DIALPLAN.UPDATE";
    String EVENT_DIALPLAN_DELETE = "VOICE.DIALPLAN.DELETE";
    String EVENT_DIALPLAN_ASSIGN = "VOICE.DIALPLAN.ASSIGN";
    String EVENT_IPND_CREATE = "VOICE.IPND.CREATE";
    String EVENT_IPND_REPLACE = "VOICE.IPND.REPLACE";
    String EVENT_IPND_DELETE = "VOICE.IPND.DELETE";
    String EVENT_IPND_LOCID = "VOICE.IPND.LOCID";
    String EVENT_IPND_ASSIGN = "VOICE.IPND.ASSIGN";

    List<VoiceTrunkResponse> listTrunks(String id, String domainId, String type, String keyword);

    VoiceTrunkSecretResponse addTrunk(String domainId, String offeringId, String alias, String callerId, String subnets, String ipAuth, Integer channels, String geoip, String providerId);

    VoiceTrunkResponse updateTrunk(String id, String alias, String callerId, String subnets, String ipAuth, Integer channels, String geoip, Boolean cidPrivacy, Boolean cidMask);

    VoiceTrunkSecretResponse rotateTrunkPassword(String id);

    VoiceTrunkSecretResponse revealTrunkPassword(String id);

    String deleteTrunk(String id);

    VoiceTrunkResponse addTeamsDr(String domainId, String offeringId, String sipTrunk, Integer channels, String alias);

    VoiceTrunkResponse updateTeamsChannels(String id, Integer channels);

    String cancelTeamsDr(String id);

    VoiceTrunkResponse addTeamsOc(String domainId, String offeringId, String tenant);

    List<VoiceNumberResponse> listNumbers(String id, String domainId, String keyword, Boolean details);

    VoiceNumberResponse updateNumberRouting(String id, String destinationsJson);

    VoiceNumberResponse updateNumber(String id, String alias);

    VoiceNumberResponse setEmergencyLocation(String id, String locationId);

    String cancelNumber(String id, String confirmation);

    List<VoiceDialplanResponse> listDialplans(String id, String domainId);

    VoiceDialplanResponse createDialplan(String domainId, String name, String providerId);

    VoiceDialplanResponse updateDialplan(String id, String name, Boolean active, String destinationsJson);

    String deleteDialplan(String id);

    VoiceDialplanResponse assignDialplanNumbers(String id, String numbers, Boolean replaceDestinations);

    List<VoiceEmergencyLocationResponse> listEmergencyLocations(String domainId);

    List<VoiceEmergencyLocationResponse> listEmergencyLocations(String id, String domainId, Boolean unmatched, Boolean unused);

    List<VoiceEmergencyAddressResponse> searchEmergencyAddress(String query, String domainId, String locId);

    VoiceEmergencyLocationResponse createEmergencyLocation(EmergencyLocationSpecCmd spec, String domainId, String numbers, boolean allowDuplicate, String providerId,
            boolean validateOnly);

    VoiceEmergencyLocationResponse replaceEmergencyLocation(String id, EmergencyLocationSpecCmd spec);

    String deleteEmergencyLocation(String id);

    VoiceEmergencyLocationResponse setEmergencyLocationLocId(String id, String locId, String source);

    VoiceEmergencyLocationResponse assignEmergencyLocationNumbers(String id, String numbers);

    /** Starts the bulk LocID match; returns a note naming the job. */
    String matchEmergencyLocations();

    List<VoiceCallFlowResponse> listCallFlows(String domainId);
}
