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
package org.apache.cloudstack.voice.numbers.api.command;

import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;

/** The fields create and replace share (DESIGN 21.4): the picked address (Carbon parts or typed text), the LocID, the IPND contact and the name. */
public abstract class EmergencyLocationSpecCmd extends BaseCmd {
    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Location name, e.g. 'Customer, LOCALITY, STATE'")
    private String name;

    @Parameter(name = "locid", type = CommandType.STRING, required = false, description = "nbn LocID (LOC + 12 digits); kept in CloudStack only")
    private String locId;

    @Parameter(name = "locsource", type = CommandType.STRING, required = false, description = "carbon, siteconnection or manual (default: carbon when parts are given)")
    private String locSource;

    @Parameter(name = "parts", type = CommandType.STRING, required = false, length = 4096,
            description = "The picked Carbon candidate's structured address as JSON (searchVoiceEmergencyAddress parts); prefills the IPND fields")
    private String parts;

    @Parameter(name = "formatted", type = CommandType.STRING, required = false, length = 512, description = "The picked candidate's formatted address")
    private String formatted;

    @Parameter(name = "address", type = CommandType.STRING, required = false, length = 512,
            description = "Free-text address when no candidate was picked (administrators only); OTW validates it")
    private String address;

    @Parameter(name = "contactname", type = CommandType.STRING, required = true, description = "IPND contact: surname or organisation (40 characters)")
    private String contactName;

    @Parameter(name = "contactname2", type = CommandType.STRING, required = false, description = "IPND contact: given name (40 characters)")
    private String contactName2;

    @Parameter(name = "contactphone", type = CommandType.STRING, required = true, description = "IPND contact number (Australian)")
    private String contactPhone;

    @Parameter(name = "findingname", type = CommandType.STRING, required = false, description = "Directory listing name (listed numbers only)")
    private String findingName;

    @Parameter(name = "otwaddress", type = CommandType.STRING, required = false, description = "The OTW step-2 candidate to confirm, from an earlier refusal that listed several")
    private String otwAddress;

    public String getName() {
        return name;
    }

    public String getLocId() {
        return locId;
    }

    public String getLocSource() {
        return locSource;
    }

    public String getParts() {
        return parts;
    }

    public String getFormatted() {
        return formatted;
    }

    public String getAddress() {
        return address;
    }

    public String getContactName() {
        return contactName;
    }

    public String getContactName2() {
        return contactName2;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public String getFindingName() {
        return findingName;
    }

    public String getOtwAddress() {
        return otwAddress;
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
