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
package org.apache.cloudstack.siteconnection.driver;

import java.util.ArrayList;
import java.util.List;

/** A carrier service as read from the carrier API, normalised. */
public class RemoteService {
    public String externalId;
    public String name;
    /** INTERNET, MPLS or L2. */
    public String connectionType;
    public String accessType;
    public String technology;
    public String status;
    public String planName;
    /** Mbps. */
    public Integer speedDown;
    public Integer speedUp;
    public String serviceIdentifier;
    public String locationId;
    public String address;
    public List<String> tags = new ArrayList<>();
    /** JSON array of {ip,type,rdns}. */
    public String ipAddressesJson;
    /** JSON object of carrier-specific fields. */
    public String detailsJson;
}
