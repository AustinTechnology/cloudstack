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
package org.apache.cloudstack.voice.spi;

import java.time.Instant;
import java.util.List;

/** Implemented by the numbers lane; used by ordering, pbx, cdr and rating. */
public interface VoiceNumberService {
    /** Replaces a number's destinations, preserving its IPND location. */
    void route(String number, List<Destination> destinations, Long actorUserId);

    /** Points the numbers at a dialplan; this replaces all their other destinations. */
    void assignDialplan(long dialplanCarrierId, List<String> numbers, Long actorUserId);

    OwnerRef findOwner(String number, Instant instant);

    /** The trunk used to pick the offering for a number's inbound calls and DID prices (DESIGN 6.4), or null. */
    TrunkRef ratingTrunk(String number, Instant instant);
}
