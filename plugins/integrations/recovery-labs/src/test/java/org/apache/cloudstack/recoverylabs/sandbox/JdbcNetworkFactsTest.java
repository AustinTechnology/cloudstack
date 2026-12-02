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

import java.util.List;

import org.junit.Test;

/** How the CloudStack rows that the pool must avoid are read (the SQL itself is EXPLAINed by tools/db_check_sandbox.sh). */
public class JdbcNetworkFactsTest {
    @Test
    public void vlanIdsComeOutOfBroadcastUrisAndPublicRanges() {
        assertEquals(1005, JdbcNetworkFacts.vlanOf("vlan://1005"));
        assertEquals(120, JdbcNetworkFacts.vlanOf(" vlan://120 "));
        assertEquals(1010, JdbcNetworkFacts.vlanOf("pvlan://1010-i"));
        assertEquals(40, JdbcNetworkFacts.vlanOf("40"));
        assertEquals(-1, JdbcNetworkFacts.vlanOf("vlan://untagged"));
        assertEquals(-1, JdbcNetworkFacts.vlanOf("untagged"));
        assertEquals(-1, JdbcNetworkFacts.vlanOf("vxlan://5001"));
        assertEquals(-1, JdbcNetworkFacts.vlanOf(null));
    }

    @Test
    public void guestRangesOfAPhysicalNetworkAreParsedFromItsVnetText() {
        List<VlanRules.Range> one = JdbcNetworkFacts.ranges("1001-1099", "physical network Guest");
        assertEquals(1, one.size());
        assertTrue(one.get(0).contains(1001) && one.get(0).contains(1099));
        assertEquals(2, JdbcNetworkFacts.ranges("100-200;300-400", "p").size());
        assertEquals(2, JdbcNetworkFacts.ranges("100-200, 250", "p").size());
        assertTrue(JdbcNetworkFacts.ranges("", "p").isEmpty());
        assertTrue(JdbcNetworkFacts.ranges("garbage", "p").isEmpty());
    }
}
