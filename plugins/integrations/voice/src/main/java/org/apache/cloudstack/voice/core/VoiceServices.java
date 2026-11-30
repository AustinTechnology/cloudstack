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
package org.apache.cloudstack.voice.core;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.apache.cloudstack.voice.spi.CallToRate;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.OfferingRef;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.RatedCall;
import org.apache.cloudstack.voice.spi.TrunkCreated;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.TrunkSpec;
import org.apache.cloudstack.voice.spi.VoiceNumberService;
import org.apache.cloudstack.voice.spi.VoiceOfferingService;
import org.apache.cloudstack.voice.spi.VoiceRatingService;
import org.apache.cloudstack.voice.spi.VoiceTrunkService;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Resolves the cross-lane interfaces whose owning lane may not have landed (DESIGN 1.2). A lane that implements one declares a bean of the
 * interface in its own context; this resolver prefers it and otherwise returns a stub that throws {@link UnsupportedOperationException}.
 * Lanes call each other only through here, never through a concrete class.
 */
public class VoiceServices {
    @Autowired(required = false)
    private List<VoiceTrunkService> trunkServices;
    @Autowired(required = false)
    private List<VoiceNumberService> numberServices;
    @Autowired(required = false)
    private List<VoiceOfferingService> offeringServices;
    @Autowired(required = false)
    private List<VoiceRatingService> ratingServices;

    private static <T> T first(List<T> l, T stub) {
        return l == null || l.isEmpty() ? stub : l.get(0);
    }

    public VoiceTrunkService trunks() {
        return first(trunkServices, new StubTrunks());
    }

    public VoiceNumberService numbers() {
        return first(numberServices, new StubNumbers());
    }

    public VoiceOfferingService offerings() {
        return first(offeringServices, new StubOfferings());
    }

    public VoiceRatingService rating() {
        return first(ratingServices, new StubRating());
    }

    public boolean hasTrunks() {
        return trunkServices != null && !trunkServices.isEmpty();
    }

    public boolean hasOfferings() {
        return offeringServices != null && !offeringServices.isEmpty();
    }

    private static UnsupportedOperationException notInstalled(String what) {
        return new UnsupportedOperationException(what + " is not installed in this build");
    }

    /** Stubs: the owning lane has not landed. */
    static final class StubTrunks implements VoiceTrunkService {
        @Override
        public TrunkCreated create(TrunkSpec spec) {
            throw notInstalled("The numbers lane (VoiceTrunkService)");
        }

        @Override
        public TrunkRef find(String sipUser) {
            throw notInstalled("The numbers lane (VoiceTrunkService)");
        }

        @Override
        public String fetchPassword(TrunkRef trunk) {
            throw notInstalled("The numbers lane (VoiceTrunkService)");
        }
    }

    static final class StubNumbers implements VoiceNumberService {
        @Override
        public void route(String number, List<Destination> destinations, Long actorUserId) {
            throw notInstalled("The numbers lane (VoiceNumberService)");
        }

        @Override
        public void assignDialplan(long dialplanCarrierId, List<String> numbers, Long actorUserId) {
            throw notInstalled("The numbers lane (VoiceNumberService)");
        }

        @Override
        public OwnerRef findOwner(String number, Instant instant) {
            throw notInstalled("The numbers lane (VoiceNumberService)");
        }

        @Override
        public TrunkRef ratingTrunk(String number, Instant instant) {
            throw notInstalled("The numbers lane (VoiceNumberService)");
        }
    }

    static final class StubOfferings implements VoiceOfferingService {
        @Override
        public OfferingRef offeringFor(long trunkId, Instant instant) {
            throw notInstalled("The rating lane (VoiceOfferingService)");
        }

        @Override
        public void startTrunkOffering(long trunkId, long offeringId, Instant from, Long actorUserId) {
            throw notInstalled("The rating lane (VoiceOfferingService)");
        }

        @Override
        public BigDecimal didPrice(long offeringId, String didType) {
            throw notInstalled("The rating lane (VoiceOfferingService)");
        }
    }

    static final class StubRating implements VoiceRatingService {
        @Override
        public List<RatedCall> rate(List<CallToRate> calls) {
            throw notInstalled("The rating lane (VoiceRatingService)");
        }
    }
}
