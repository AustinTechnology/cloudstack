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
package org.apache.cloudstack.voice.phones;

import java.util.List;

import org.apache.cloudstack.voice.core.api.response.VoiceSecretResponse;
import org.apache.cloudstack.voice.phones.api.response.VoicePhoneOptionsResponse;
import org.apache.cloudstack.voice.phones.api.response.VoicePhoneResponse;

import com.cloud.utils.component.PluggableService;

/** The phones lane's API surface (DESIGN 5.2, 7.5, 18). */
public interface PhonesService extends PluggableService {
    String EVENT_ADD = "VOICE.PHONE.ADD";
    String EVENT_UPDATE = "VOICE.PHONE.UPDATE";
    String EVENT_MOVE = "VOICE.PHONE.MOVE";
    String EVENT_REPROVISION = "VOICE.PHONE.REPROVISION";
    String EVENT_REBOOT = "VOICE.PHONE.REBOOT";
    String EVENT_REMOVE = "VOICE.PHONE.REMOVE";
    String EVENT_PIN_READ = "VOICE.PHONE.PIN.READ";

    List<VoicePhoneResponse> listPhones(String id, String pbxId, String domainId, String state);

    VoicePhoneOptionsResponse listPhoneOptions(String pbxId, String model);

    String addPhone(String pbxId, String mac, String model, String extension, String method, String template);

    String updateExtension(String id, String extension, boolean reboot);

    String movePhone(String id, String pbxId, String extension, String method, boolean reboot);

    String reprovisionPhone(String id);

    String rebootPhone(String id);

    String removePhone(String id, String confirmation);

    VoiceSecretResponse getRpsPin(String id);
}
