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
package org.apache.cloudstack.halopsa.provisioning.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** One row of the admin-managed catalogue map: a Halo catalogue item and what it deploys (DESIGN 2.5). */
public class CatalogItem {
    public static final String VM = "vm";
    public static final String NETWORK = "network";
    public static final String VPC = "vpc";
    public static final String PUBLIC_IP = "public_ip";
    public static final String VOLUME = "volume";

    public long id;
    public String uuid;
    public long haloItemId;
    public String kind;
    public String zoneUuid;
    public String serviceOfferingUuid;
    public String diskOfferingUuid;
    public String templateUuid;
    public String networkOfferingUuid;
    public String vpcOfferingUuid;
    /** Default {@code key=value} parameters (name, template, vcpu, ...) applied under the order line's own. */
    public Map<String, String> defaults = new LinkedHashMap<>();
    public boolean enabled = true;

    /** The kinds the engine deploys in v1. {@code vpc}, {@code public_ip} and {@code volume} are accepted in the map but left for a human (DESIGN departure, see the lane notes). */
    public boolean isAutomated() {
        return VM.equals(kind) || NETWORK.equals(kind);
    }
}
