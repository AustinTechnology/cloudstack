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
package org.apache.cloudstack.voice.numbers;

import java.time.Instant;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.VoiceNumberService;

/** The numbers lane's side of the cross-lane number interface (DESIGN 1.2): ordering routes new DIDs, the CDR lane attributes calls, rating picks an offering. */
public class VoiceNumberServiceImpl implements VoiceNumberService {
    @Inject
    private NumbersRouting routing;

    @Override
    public void route(String number, List<Destination> destinations, Long actorUserId) {
        routing.routeInternal(NumbersRouting.normalise(number), destinations, actorUserId);
    }

    @Override
    public void assignDialplan(long dialplanCarrierId, List<String> numbers, Long actorUserId) {
        routing.assignInternal(dialplanCarrierId, numbers, actorUserId);
    }

    @Override
    public OwnerRef findOwner(String number, Instant instant) {
        return routing.findOwner(number, instant);
    }

    @Override
    public TrunkRef ratingTrunk(String number, Instant instant) {
        return routing.ratingTrunk(number, instant);
    }
}
