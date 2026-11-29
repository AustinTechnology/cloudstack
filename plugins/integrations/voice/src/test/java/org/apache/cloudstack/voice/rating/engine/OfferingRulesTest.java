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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

public class OfferingRulesTest {

    private static Map<String, RateRow> fullCard() {
        return new LinkedHashMap<>(SeedFixtures.card(1, "PAYG").rates);
    }

    private static void refused(Runnable r, String contains) {
        try {
            r.run();
            fail("expected a refusal containing: " + contains);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(contains));
        }
    }

    private static final Set<String> CATS = new LinkedHashSet<>(Arrays.asList("national", "mobile"));

    @Test
    public void aDraftIsEditableAndAUsedOfferingKeepsOnlyNameTextStateAndDomains() {
        OfferingRules.checkEditable(false, true);
        OfferingRules.checkEditable(true, false);
        refused(() -> OfferingRules.checkEditable(true, true), "read-only");
    }

    @Test
    public void onlyADraftCanBeDeleted() {
        OfferingRules.checkRemovable(false);
        refused(() -> OfferingRules.checkRemovable(true), "inactive");
    }

    @Test
    public void theLaunchCardsAreValid() {
        for (String n : new String[] {"PAYG", "Unlimited"}) {
            RateCard c = SeedFixtures.card(1, n);
            OfferingRules.validate("sip", c.planType, c.planCategories, null, c.rates, SeedFixtures.didPrices(n));
        }
    }

    @Test
    public void everyCategoryNeedsARowAndInternationalIsMarkupOnly() {
        Map<String, RateRow> rates = fullCard();
        rates.remove("operator");
        refused(() -> OfferingRules.validate("sip", "payg", CATS, null, rates, Collections.emptyMap()), "operator");
        Map<String, RateRow> intl = fullCard();
        intl.put("international", RateRow.rate("international", "0", "0", "0.5"));
        refused(() -> OfferingRules.validate("sip", "payg", CATS, null, intl, Collections.emptyMap()), "International is always markup");
        Map<String, RateRow> noMult = fullCard();
        noMult.put("operator", new RateRow("operator", true, null, null, null, null));
        refused(() -> OfferingRules.validate("sip", "payg", CATS, null, noMult, Collections.emptyMap()), "multiplier");
    }

    @Test
    public void planAndAllowanceAndPricesAreChecked() {
        Map<String, RateRow> rates = fullCard();
        refused(() -> OfferingRules.validate("sip", "allowance", CATS, null, rates, Collections.emptyMap()), "allowance minutes");
        OfferingRules.validate("sip", "allowance", CATS, 60, rates, Collections.emptyMap());
        refused(() -> OfferingRules.validate("pbx", "payg", CATS, null, rates, Collections.emptyMap()), "Trunk type");
        refused(() -> OfferingRules.validate("sip", "monthly", CATS, null, rates, Collections.emptyMap()), "Call plan");
        refused(() -> OfferingRules.validate("sip", "payg", new LinkedHashSet<>(Arrays.asList("local")), null, rates, Collections.emptyMap()), "Plan categories");
        Map<String, BigDecimal> bad = new HashMap<>();
        bad.put("fnn", new BigDecimal("-1"));
        refused(() -> OfferingRules.validate("sip", "payg", CATS, null, rates, bad), "negative");
        Map<String, BigDecimal> unknown = new HashMap<>();
        unknown.put("sat", BigDecimal.ONE);
        refused(() -> OfferingRules.validate("sip", "payg", CATS, null, rates, unknown), "Unknown DID type");
    }

    @Test
    public void theSeededDidPricesMatchTheDesign() {
        Map<String, BigDecimal> p = SeedFixtures.didPrices("Unlimited");
        assertEquals(0, new BigDecimal("1").compareTo(p.get("fnn")));
        assertEquals(0, new BigDecimal("10").compareTo(p.get("1300")));
        assertEquals(0, new BigDecimal("10").compareTo(p.get("1800")));
        assertEquals(0, new BigDecimal("800").compareTo(p.get("13")));
        assertEquals("no mobile DIDs are offered", null, p.get("mobile"));
        assertEquals(p, SeedFixtures.didPrices("PAYG"));
    }
}
