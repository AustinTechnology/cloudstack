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

import java.util.Set;

import com.cloud.utils.component.Adapter;

/**
 * A carrier (DESIGN 2.1). OTW is the only implementation. The driver is split into facets so that each lane writes its own
 * {@code Otw<Facet>} class and shares the provider's session; a missing capability makes the matching UI action read
 * "Not supported by this carrier".
 */
public interface VoiceCarrierDriver extends Adapter {
    /** The provider type this driver serves ({@code otw}). */
    String type();

    Set<Capability> capabilities();

    /** Trunks, registrations, DIDs, routing, dialplans, IPND locations and call flows. */
    CarrierNumbers numbers(VoiceProvider provider);

    CarrierOrdering ordering(VoiceProvider provider);

    CarrierPorting porting(VoiceProvider provider);

    CarrierTeams teams(VoiceProvider provider);

    CarrierCdr cdr(VoiceProvider provider);

    /** Login and a whoami check that the session is on the provider's account. Reads only. */
    TestResult test(VoiceProvider provider);
}
