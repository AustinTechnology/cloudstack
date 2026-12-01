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

import java.util.List;

/**
 * An address search backed by a site connection provider (DESIGN Voice 21.3a). Implemented by Site Connections for each enabled Carbon provider
 * and registered in {@link AddressLookupRegistry}, so another module (Voice) can search without a second carrier client, a second login or a
 * second call budget. Read only: nothing here writes to the carrier.
 */
public interface AddressLookup {
    /** The site connection provider's uuid. */
    String providerUuid();

    String providerName();

    /** False while the provider is disabled or its carrier cannot be reached. */
    boolean providerReady();

    /**
     * Free-text address search (one carrier call, taken from the provider's shared per-minute budget).
     *
     * @throws AddressLookupBusyException when the lookup share of the budget is spent; never queued or retried
     */
    List<AddressCandidate> search(String query);

    /** LocIDs the carrier already gave for this domain's own site connections, with their address. No carrier call. */
    List<AddressCandidate> knownLocations(long domainId);
}
