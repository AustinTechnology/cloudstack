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

/**
 * What the OTW create wizard needs (DESIGN 21.3, IPND-LOCID 2.2). Either {@link #rawAddress} (free text) or the components ({@link #number},
 * {@link #street}, {@link #locality}, {@link #postcode}, {@link #state} required) is sent. The listing name is optional and only for listed
 * numbers; the list code, usage code and customer name are set by OTW.
 */
public class CarrierIpndCreate {
    public String contactName1;
    public String contactName2;
    public String findingName;
    public String contactPhone;
    public String locationName;

    public String rawAddress;

    public String levelNumber;
    public String flatNumber;
    /** OTW's flat type for the step-2 override ("Unit", "Shop", "Office", "Suite", "Kiosk", ...); null with a flat number means Unit. */
    public String unitType;
    /** OTW's floor type for the step-2 override; null with a level means "Level". */
    public String floorType;
    public String number;
    public String buildingName;
    public String street;
    public String streetType;
    public String streetSuffix;
    public String locality;
    public String postcode;
    public String state;

    /** The address the caller expects OTW to offer at step 2 (used to pick among several validated candidates). */
    public String expectedAddress;
    /** An explicit step-2 candidate value (from an earlier refusal that listed them). */
    public String addressChoice;
    /** Stop after step 1 and report OTW's validated candidates (the "validation preview"); nothing is named or created. */
    public boolean validateOnly;
    /** Receives each wizard step's form shape as it happens, so a failure part-way still leaves the trace in the job. */
    public java.util.function.Consumer<String> onStep;

    public boolean components() {
        return rawAddress == null || rawAddress.trim().isEmpty();
    }
}
