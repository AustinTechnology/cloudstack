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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** DESIGN 6.1: the NIC line and the rule that every NIC carries the lab tag. */
public class NicRulesTest {
    private static JsonNode cfg(String json) throws Exception {
        return new ObjectMapper().readTree(json);
    }

    @Test
    public void retagKeepsModelAndMacAndMovesTheNicToTheLabBridgeAndTag() {
        assertEquals("virtio=BC:24:11:AA:BB:CC,bridge=vmbr9,tag=1100,firewall=1,link_down=0",
                NicRules.retag("virtio=BC:24:11:AA:BB:CC,bridge=vmbr0,firewall=1,tag=100,link_down=1", "vmbr9", 1100));
    }

    @Test
    public void retagDropsATrunkAndAnOldTag() {
        String out = NicRules.retag("e1000=AA:BB:CC:00:00:01,bridge=vmbr0,tag=5,trunks=10;20;30", "vmbr9", 1101);
        assertTrue(out, out.startsWith("e1000=AA:BB:CC:00:00:01,bridge=vmbr9,tag=1101"));
        assertTrue(out, !out.contains("trunks") && !out.contains("tag=5"));
    }

    @Test
    public void retagHandlesTheOldModelEqualsForm() {
        assertEquals("bridge=vmbr9,tag=1100,model=virtio,macaddr=AA:BB:CC:00:00:02,link_down=0",
                NicRules.retag("model=virtio,macaddr=AA:BB:CC:00:00:02,bridge=vmbr0", "vmbr9", 1100));
    }

    @Test
    public void aNicOnTheLabTagAndBridgeIsIsolatedAnythingElseIsNot() {
        assertNull(NicRules.problem("net0", "virtio=AA:BB:CC:00:00:01,bridge=vmbr9,tag=1100", "vmbr9", 1100));
        assertNotNull(NicRules.problem("net0", "virtio=AA:BB:CC:00:00:01,bridge=vmbr9", "vmbr9", 1100));
        assertNotNull(NicRules.problem("net0", "virtio=AA:BB:CC:00:00:01,bridge=vmbr9,tag=1101", "vmbr9", 1100));
        assertNotNull(NicRules.problem("net0", "virtio=AA:BB:CC:00:00:01,bridge=vmbr0,tag=1100", "vmbr9", 1100));
        assertTrue(NicRules.problem("net0", "virtio=AA:BB:CC:00:00:01,bridge=vmbr9,tag=1100,trunks=1;2", "vmbr9", 1100).contains("trunk"));
    }

    @Test
    public void firstProblemLooksAtEveryNicInOrder() throws Exception {
        JsonNode ok = cfg("{\"name\":\"x\",\"net0\":\"virtio=A,bridge=vmbr9,tag=1100\",\"net1\":\"virtio=B,bridge=vmbr9,tag=1100\"}");
        assertNull(NicRules.firstProblem(ok, "vmbr9", 1100));
        JsonNode bad = cfg("{\"net0\":\"virtio=A,bridge=vmbr9,tag=1100\",\"net1\":\"virtio=B,bridge=vmbr0\",\"net10\":\"virtio=C,bridge=vmbr9\"}");
        assertTrue(NicRules.firstProblem(bad, "vmbr9", 1100).startsWith("net1 "));
        assertEquals(3, NicRules.nics(bad).size());
        assertEquals("net10", NicRules.nics(bad).keySet().toArray()[2]);
    }
}
