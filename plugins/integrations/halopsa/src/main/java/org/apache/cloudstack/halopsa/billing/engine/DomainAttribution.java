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
package org.apache.cloudstack.halopsa.billing.engine;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import org.apache.cloudstack.halopsa.spi.Resolution;

/** Domain-level attribution for external meters: their rows carry a domain id, not a CloudStack resource. */
public interface DomainAttribution {
    /** The Halo client (and effect class) a domain belongs to at {@code at}; empty = unmapped. */
    Optional<Resolution> resolve(long domainId, Instant at);

    /** Domains with a domain-scope mapping row to the client at {@code at}. */
    Set<Long> domainsOf(long haloClientId, Instant at);
}
