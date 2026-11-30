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

import java.time.Instant;
import java.util.List;

import org.apache.cloudstack.voice.spi.TrunkRef;

/** Persistence of the PBX lane over {@code voice_pbx}, {@code voice_pbx_extension} and {@code voice_pbx_spec}. Encryption happens inside. */
public interface PbxRepo {
    /** One extension in the display cache ({@code voice_pbx_extension}). */
    class ExtRow {
        public long pbxExtId;
        public String number;
        public String name;
        public boolean online;
        public Instant lastSeen;

        public ExtRow() {
        }

        public ExtRow(long pbxExtId, String number, String name, boolean online, Instant lastSeen) {
            this.pbxExtId = pbxExtId;
            this.number = number;
            this.name = name;
            this.online = online;
            this.lastSeen = lastSeen;
        }
    }

    PbxRow find(String uuid);

    PbxRow findById(long id);

    /** Inserts a Yeastar PSE row in {@code pending} (the watchdog's clock starts at the first Running observation). */
    PbxRow insertPending(String uuid, String name, String vmUuid);

    List<PbxRow> all();

    /** PSE rows with a VM that may still be in the setup wizard. */
    List<PbxRow> setupCandidates();

    void setSetupState(String uuid, String state);

    void setEndpoint(String uuid, String baseUrl, String tlsSha256);

    void setAdminPassword(String uuid, String plaintext);

    void clearAdminPassword(String uuid);

    /** The decrypted admin password generated for this PBX, or null. Only the setup flow reads it (re-use on resume). */
    String adminPassword(String uuid);

    void setApiCredentials(String uuid, String clientId, String clientSecret);

    void setTrunk(String uuid, long trunkId);

    void setVersion(String uuid, String version, String capacityJson);

    void setHealth(String uuid, String health, Instant lastSync);

    void setRunningSince(String uuid, Instant since);

    void setWatchdogStopped(String uuid, Instant at);

    String loadSpec(String uuid);

    void saveSpec(String uuid, String specJson);

    /** Replaces the display cache of a PBX's extensions with {@code current}; rows not seen are deleted. */
    void replaceExtensions(long pbxId, List<ExtRow> current, Instant seen);

    List<ExtRow> extensions(long pbxId);

    /** {@code [total, online]} extensions in the cache. */
    int[] extensionCount(long pbxId);

    /** {@code [total, unregistered]} of the active phones of a PBX from the phones lane's {@code voice_phone}; zeros when that table does not exist. */
    int[] phoneCounts(long pbxId);

    /** The OTW trunk a PBX points at, from the numbers lane's {@code voice_trunk}; null when the table or row does not exist. */
    TrunkRef trunkRef(long trunkId);

    /** The offering's numeric id for a uuid, from the rating lane's {@code voice_offering}; null when unknown. */
    Long offeringId(String uuid);
}
