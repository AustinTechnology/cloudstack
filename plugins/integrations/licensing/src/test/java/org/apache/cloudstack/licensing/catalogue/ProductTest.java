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
package org.apache.cloudstack.licensing.catalogue;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class ProductTest {

    private static JsonNode seed() throws Exception {
        try (InputStream in = ProductTest.class.getResourceAsStream(CatalogueManager.SEED_RESOURCE)) {
            return new ObjectMapper().readTree(in);
        }
    }

    @Test
    public void everySeedProductIsValidAndTheDecidedFlagsAreSet() throws Exception {
        Set<String> keys = new HashSet<>();
        Map<String, Product> byKey = new HashMap<>();
        for (JsonNode n : seed().path("products")) {
            Product p = new Product();
            Map<String, String> m = new HashMap<>();
            n.fields().forEachRemaining(e -> m.put(e.getKey(), e.getValue().asText()));
            p.key = m.remove("key");
            p.apply(m);
            p.validFrom = LocalDate.parse("2026-12-01");
            p.validate();
            assertTrue("duplicate " + p.key, keys.add(p.key));
            byKey.put(p.key, p);
        }
        assertEquals(11, keys.size());
        // Q1 (2 Dec 2026): per VM in 2-core packs with an 8-core minimum is what is reported; host-core rows are information
        assertTrue(byKey.get("win.vm.core2").reportable);
        assertEquals(Integer.valueOf(2), byKey.get("win.vm.core2").packSize);
        assertEquals(Integer.valueOf(8), byKey.get("win.vm.core2").minPerVm);
        assertTrue(!byKey.get("win.std.core").reportable && !byKey.get("win.dc.core").reportable);
        assertTrue(byKey.get("win.vm.vcpu").billable && "spla.win.vcpu".equals(byKey.get("win.vm.vcpu").meterKey));
        assertEquals(Integer.valueOf(2), Integer.valueOf(byKey.get("sql.std.core").meterDivisor));
        for (JsonNode e : seed().path("exemptions")) {
            assertEquals("ROOT", e.path("domain").asText());
            assertEquals("internal", e.path("reason").asText());
            assertTrue(!e.path("report").asBoolean() && !e.path("bill").asBoolean());
        }
        assertEquals(4, seed().path("exemptions").size());
    }

    private static Product base() {
        Product p = new Product();
        p.key = "app.test";
        p.name = "Test";
        p.family = "app";
        p.unit = "vm";
        p.basis = Product.DECLARED_QTY;
        p.assignScope = "vm,domain";
        p.validFrom = LocalDate.parse("2026-12-01");
        return p;
    }

    private static void refuses(Product p, String fragment) {
        try {
            p.validate();
            fail("expected a refusal containing " + fragment);
        } catch (CloudRuntimeException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(fragment));
        }
    }

    @Test
    public void refusesWhatTheEngineCannotEvaluate() {
        base().validate();
        Product p = base();
        p.key = "Bad Key";
        refuses(p, "key");
        p = base();
        p.basis = "host_core";
        refuses(p, "os_class");
        p = base();
        p.assignScope = "directory";
        refuses(p, "vm or domain");
        p = base();
        p.billable = true;
        refuses(p, "meterkey");
        p = base();
        p.packSize = 0;
        refuses(p, "1 or more");
        p = base();
        p.assignScope = "weird";
        refuses(p, "assignscope token");
    }

    @Test
    public void inForceUsesAnExclusiveEnd() {
        Product p = base();
        p.validTo = LocalDate.parse("2027-01-01");
        assertTrue(p.inForceOn(LocalDate.parse("2026-12-31")));
        assertTrue(!p.inForceOn(LocalDate.parse("2027-01-01")));
        assertTrue(!p.inForceOn(LocalDate.parse("2026-11-30")));
    }
}
