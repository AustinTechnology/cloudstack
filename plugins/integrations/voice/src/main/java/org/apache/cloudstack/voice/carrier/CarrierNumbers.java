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
package org.apache.cloudstack.voice.carrier;

import java.util.List;
import java.util.Map;

/** Numbers facet (DESIGN 2.3). Implemented by the numbers lane as {@code OtwNumbers}. */
public interface CarrierNumbers {
    List<CarrierTrunk> listTrunks();

    Map<String, TrunkRegistration> registrations();

    /** Creates a trunk; the generated password comes back from the same page load. */
    CreatedTrunk addTrunk(TrunkChange change);

    void editTrunk(String sipUser, TrunkChange change);

    /** Picks the generated password on the edit page and posts from that same page load. Returns the new password. */
    String rotateTrunkPassword(String sipUser);

    /** A live read of the current password by SIP user (one request). Never stored. */
    String readTrunkPassword(String sipUser);

    void deleteTrunk(String sipUser);

    List<CarrierDid> listDids();

    CarrierDidDetail getDid(String number);

    /** Replaces the destinations. Re-sends the current IPND location unless {@code ipndLocation} is given. */
    void routeDid(String number, List<org.apache.cloudstack.voice.spi.Destination> destinations, String alias, String ipndLocation);

    void setDid(String number, String alias, String ipndLocation);

    void cancelDid(String number);

    List<CarrierDialplan> listDialplans();

    CarrierDialplan getDialplan(long id);

    CarrierDialplan createDialplan(String name);

    CarrierDialplan editDialplan(long id, String name, Boolean active, List<org.apache.cloudstack.voice.spi.Destination> destinations);

    /** Assigning DIDs to a dialplan replaces their other destinations. */
    CarrierDialplan assignDialplan(long id, List<String> numbers);

    void deleteDialplan(long id);

    List<CarrierIpndLocation> listIpndLocations();

    /** The structured IPND record (one XHR read). */
    CarrierIpndDetail ipndDetail(String carrierId);

    /** Numbers using the location, read live. */
    List<String> ipndNumbers(String carrierId);

    /** IPND Manager rejections OTW reports for the location (normally empty). */
    List<String> ipndUploadErrors(String carrierId);

    /** Runs OTW's three-step create wizard once (never retried) and finds the new location in the list. */
    CarrierIpndCreated createIpnd(CarrierIpndCreate request);

    /** Moves the numbers to the location ({@code POST /voice/ipnd/assign_indials}); the DID forms are not touched. */
    void assignIpnd(String carrierId, List<String> numbers);

    /** Deletes the location; the caller has checked that no number uses it. */
    void deleteIpnd(String carrierId);

    List<CarrierCallFlow> listCallFlows();
}
