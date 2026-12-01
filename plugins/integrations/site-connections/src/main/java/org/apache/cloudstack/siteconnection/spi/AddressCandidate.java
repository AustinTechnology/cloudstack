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
package org.apache.cloudstack.siteconnection.spi;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One premises an address search returned: the nbn LocID, the carrier's formatted address and its structured parts (Carbon {@code raw_data}:
 * {@code unit_type_code}, {@code unit_number}, {@code level_number}, {@code road_number_1}, {@code road_name}, {@code road_type_code},
 * {@code locality_name}, {@code state_territory_code}, {@code postcode}, ...; every value as text, absent when null).
 */
public class AddressCandidate {
    /** {@code carbon} for a carrier search hit, {@code siteconnection} for a LocID already on one of the domain's site connections. */
    public static final String SOURCE_CARBON = "carbon";
    public static final String SOURCE_SITE_CONNECTION = "siteconnection";

    public String locId;
    public String formatted;
    public final Map<String, String> parts = new LinkedHashMap<>();
    public String source;

    public AddressCandidate() {
    }

    public AddressCandidate(String locId, String formatted, String source) {
        this.locId = locId;
        this.formatted = formatted;
        this.source = source;
    }
}
