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
package org.apache.cloudstack.recoverylabs.sandbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/** DESIGN 6.1: what may join the lab pool. */
public class VlanRulesTest {
    private static VlanRules.NetworkFacts facts(List<VlanRules.Range> ranges, Map<Integer, String> networks, Map<Integer, String> reserved) {
        return new VlanRules.NetworkFacts() {
            @Override
            public List<VlanRules.Range> guestRanges() {
                return ranges;
            }

            @Override
            public Map<Integer, String> networkVlans() {
                return networks;
            }

            @Override
            public Map<Integer, String> reservedVlans() {
                return reserved;
            }
        };
    }

    private static VlanRules.NetworkFacts realistic() {
        Map<Integer, String> networks = new HashMap<>();
        networks.put(1500, "Customer tier");
        Map<Integer, String> reserved = new HashMap<>();
        reserved.put(120, "listed in recoverylabs.sandbox.reserved.vlans (management, storage or Ceph)");
        reserved.put(2000, "a CloudStack Public IP range uses it");
        return facts(Collections.singletonList(new VlanRules.Range(1001, 1099, "physical network Guest")), networks, reserved);
    }

    @Test
    public void parsesRangesAndListsIntoSortedDistinctIds() {
        assertEquals(Arrays.asList(1100, 1101, 1102, 1110), VlanRules.parse("1110, 1100-1102,1101"));
        assertEquals(Collections.singletonList(1100), VlanRules.parse(" 1100 "));
    }

    @Test
    public void badInputIsRefusedWithAMessageTheAdminCanActOn() {
        for (String bad : new String[] {"", "  ", "abc", "1100-", "1107-1100", "0", "1", "4095", "1-4094"}) {
            try {
                VlanRules.parse(bad);
                fail("accepted '" + bad + "'");
            } catch (IllegalArgumentException e) {
                assertTrue(bad + ": " + e.getMessage(), e.getMessage().length() > 10);
            }
        }
    }

    @Test
    public void aVlanInsideAnyGuestRangeIsRefused() {
        List<String> r = VlanRules.refusals(Arrays.asList(1001, 1050, 1099, 1101), realistic());
        assertEquals(r.toString(), 3, r.size());
        assertTrue(r.get(0).contains("guest VLAN range 1001-1099 of physical network Guest"));
    }

    @Test
    public void aVlanUsedByANetworkOrReservedIsRefused() {
        List<String> r = VlanRules.refusals(Arrays.asList(1500, 120, 2000), realistic());
        assertEquals(r.toString(), 3, r.size());
        assertTrue(r.get(0).contains("Customer tier"));
        assertTrue(r.get(1).contains("reserved"));
        assertTrue(r.get(2).contains("Public"));
    }

    @Test
    public void vlan300IsRefusedEvenWhenNothingElseKnowsIt() {
        List<String> r = VlanRules.refusals(Collections.singletonList(300), facts(Collections.emptyList(), Collections.emptyMap(), Collections.emptyMap()));
        assertEquals(1, r.size());
        assertTrue(r.get(0).contains("300"));
    }

    @Test
    public void theProductionPoolOf1101To1108PassesAgainstTheProposedZone() {
        assertTrue(VlanRules.refusals(VlanRules.parse("1101-1108"), realistic()).isEmpty());
    }

    @Test
    public void vlan1100IsAlwaysRefusedEvenWhenNothingElseKnowsIt() {
        // a customer's live VLAN: refused even with no CloudStack network, range or setting naming it
        List<String> r = VlanRules.refusals(VlanRules.parse("1100-1102"), facts(Collections.emptyList(), Collections.emptyMap(), Collections.emptyMap()));
        assertEquals(1, r.size());
        assertTrue(r.get(0).contains("VLAN 1100 is never used for a lab"));
        assertTrue(r.get(0).contains("customer's live network"));
        assertTrue(VlanRules.NEVER_USE.containsKey(300));
        assertTrue(VlanRules.NEVER_USE.containsKey(1100));
    }

    @Test
    public void aBadEntryInTheReservedSettingOnlyReservesLess() {
        assertEquals(Arrays.asList(120, 200, 210, 211), VlanRules.parseLenient("120, 200, nonsense, 210-211"));
        assertTrue(VlanRules.parseLenient(null).isEmpty());
    }
}
