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

import java.util.ArrayList;
import java.util.List;

/** The location the wizard created, the step-2 candidate it confirmed, and the form shapes of each step (field names only, no values). */
public class CarrierIpndCreated {
    public String carrierId;
    public String name;
    public String confirmedAddress;
    public final List<String> trace = new ArrayList<>();
    /** Validate-only runs: OTW's step-2 candidates (value to label); a single unlisted address shows as one entry keyed "". */
    public final java.util.Map<String, String> candidates = new java.util.LinkedHashMap<>();
}
