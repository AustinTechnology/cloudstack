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
package org.apache.cloudstack.voice.rating.engine;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** Validation of an offering's definition and of edits to it (DESIGN 6.3). Pure: the manager feeds it the request and the stored {@code used} flag. */
public final class OfferingRules {
    public static final Set<String> TRUNK_TYPES = Set.of("sip", "teams_dr", "teams_oc");
    public static final Set<String> PLAN_TYPES = Set.of(RateCard.PAYG, RateCard.UNLIMITED, RateCard.ALLOWANCE);

    private OfferingRules() {
    }

    /** What an update may touch once a trunk has referenced the offering: name, display text, state and domains. Everything else is a rate-card field. */
    public static void checkEditable(boolean used, boolean touchesRateCard) {
        if (used && touchesRateCard) {
            throw new IllegalArgumentException("This offering is in use, so its rates, plan and trunk type are read-only. Copy it, edit the copy and move the trunks to it.");
        }
    }

    /** A removal is only for a draft; a used offering is made inactive instead. */
    public static void checkRemovable(boolean used) {
        if (used) {
            throw new IllegalArgumentException("This offering has been used by a trunk and cannot be deleted. Make it inactive instead.");
        }
    }

    public static void validate(String trunkType, String planType, Set<String> planCategories, Integer allowanceMinutes, Map<String, RateRow> rates, Map<String, BigDecimal> didPrices) {
        require(TRUNK_TYPES.contains(trunkType), "Trunk type must be one of " + TRUNK_TYPES);
        require(PLAN_TYPES.contains(planType), "Call plan must be one of " + PLAN_TYPES);
        require(Categories.RATED.containsAll(planCategories), "Plan categories must be among " + Categories.RATED);
        if (RateCard.ALLOWANCE.equals(planType)) {
            require(allowanceMinutes != null && allowanceMinutes > 0, "An allowance plan needs allowance minutes above zero");
        }
        for (String cat : Categories.RATED) {
            RateRow r = rates.get(cat);
            require(r != null, "Missing rate row for category " + cat);
            if (r.markup) {
                require(r.markupMultiplier != null && r.markupMultiplier.signum() >= 0, "Category " + cat + ": markup mode needs a markup multiplier of zero or more");
            } else {
                require(!Categories.INTERNATIONAL.equals(cat), "International is always markup mode");
                require(r.flagfallEx.signum() >= 0 && r.inboundPerMinEx.signum() >= 0 && r.outboundPerMinEx.signum() >= 0, "Category " + cat + ": rates cannot be negative");
            }
        }
        require(rates.size() == Categories.RATED.size(), "Unknown rate category in " + rates.keySet());
        for (Map.Entry<String, BigDecimal> e : didPrices.entrySet()) {
            require(Categories.DID_TYPES.contains(e.getKey()), "Unknown DID type " + e.getKey());
            require(e.getValue() != null && e.getValue().signum() >= 0, "DID price for " + e.getKey() + " cannot be negative");
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw new IllegalArgumentException(message);
        }
    }
}
