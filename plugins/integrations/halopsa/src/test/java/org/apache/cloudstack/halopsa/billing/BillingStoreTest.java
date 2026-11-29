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
package org.apache.cloudstack.halopsa.billing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.math.BigDecimal;

import org.apache.cloudstack.halopsa.billing.engine.PlannedLine;
import org.apache.cloudstack.halopsa.billing.engine.Sku;
import org.apache.cloudstack.halopsa.spi.OutboxState;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The pieces of the store that need no database: filter validation and the Halo write payload. */
public class BillingStoreTest {

    @Test
    public void filtersAreValidatedAndAppliedToTheSku() {
        assertNull(BillingStore.normaliseFilter(null));
        assertNull(BillingStore.normaliseFilter("  "));
        String f = BillingStore.normaliseFilter("{\"offeringUuids\":[\"a\",\"b\"],\"excludeSourceNat\":true}");
        Sku s = new Sku();
        BillingStore.applyFilter(s, f);
        assertEquals(2, s.getOfferingUuids().size());
        assertTrue(s.isExcludeSourceNat());
        try {
            BillingStore.normaliseFilter("{\"offeringUuid\":[\"a\"]}");
            fail("a typo must not silently widen the SKU");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("unknown filter key"));
        }
        try {
            BillingStore.normaliseFilter("{\"hypervisors\":\"External\"}");
            fail("a list is required");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("array"));
        }
    }

    @Test
    public void theLineWritePayloadIsASetByIdArray() throws Exception {
        JsonNode n = new ObjectMapper().readTree(BillingStore.linePayload(-28, 26639, new BigDecimal("12"), null, null));
        assertTrue(n.isArray());
        assertEquals(-28, n.get(0).get("id").asLong());
        assertEquals(26639, n.get(0).get("lines").get(0).get("id").asLong());
        assertEquals(12, n.get(0).get("lines").get(0).get("qty_order").asInt());
        assertTrue(!n.get(0).get("lines").get(0).has("item_shortdescription"));
        n = new ObjectMapper().readTree(BillingStore.linePayload(-28, 26639, new BigDecimal("98.39"), "item_shortdescription", "Backup Dec 2026 (avg GB)"));
        assertEquals("Backup Dec 2026 (avg GB)", n.get(0).get("lines").get(0).get("item_shortdescription").asText());
        assertEquals(98.39, n.get(0).get("lines").get(0).get("qty_order").asDouble(), 0.0001);
    }

    @Test
    public void outboxOutcomesMapToLineStates() {
        assertEquals(PlannedLine.State.APPLIED, ApplyRunner.stateOf(OutboxState.verified));
        assertEquals(PlannedLine.State.NO_CHANGE, ApplyRunner.stateOf(OutboxState.no_change));
        assertEquals(PlannedLine.State.DRY_RUN, ApplyRunner.stateOf(OutboxState.dry_run));
        assertEquals(PlannedLine.State.UNKNOWN, ApplyRunner.stateOf(OutboxState.unknown));
        // a write that was not sent (live read failure) stays open for the next apply, a rejected one is final
        assertEquals(PlannedLine.State.PLANNED, ApplyRunner.stateOf(OutboxState.planned));
        assertEquals(PlannedLine.State.REJECTED, ApplyRunner.stateOf(OutboxState.rejected));
        assertTrue(PlannedLine.State.PLANNED.isOpen() && PlannedLine.State.DRY_RUN.isOpen() && PlannedLine.State.UNKNOWN.isOpen());
        assertTrue(!PlannedLine.State.APPLIED.isOpen() && !PlannedLine.State.CONFLICT.isOpen() && !PlannedLine.State.REJECTED.isOpen());
    }

    @Test
    public void anExternalSkuNamesItsMeterAndAPricedLineWritesTheUnitPrice() throws Exception {
        String f = BillingStore.normaliseFilter("{\"meter\":\" voice.calls \"}");
        Sku s = new Sku();
        BillingStore.applyFilter(s, f);
        assertEquals("voice.calls", s.getMeterKey());
        try {
            BillingStore.normaliseFilter("{\"meter\":5}");
            fail("the meter is a string");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("meter"));
        }
        JsonNode n = new ObjectMapper().readTree(BillingStore.linePayload(-28, 26639, new BigDecimal("1"), new BigDecimal("123.45"), "item_shortdescription", "412 calls, 31:07:45"));
        JsonNode line = n.get(0).get("lines").get(0);
        assertEquals(1, line.get("qty_order").asInt());
        assertEquals(123.45, line.get("unit_price").asDouble(), 0.0001);
        assertEquals("412 calls, 31:07:45", line.get("item_shortdescription").asText());
        // CloudStack lines never carry a price
        assertTrue(!new ObjectMapper().readTree(BillingStore.linePayload(-28, 26639, new BigDecimal("12"), null, null)).get(0).get("lines").get(0).has("unit_price"));
    }
}
