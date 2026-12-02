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
package org.apache.cloudstack.unifios.billing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.apache.cloudstack.unifios.core.SchemaInstaller;
import org.junit.Test;

/** The billing section of schema.sql and the statements of the lane. Applying twice and the EXPLAIN audit run on MariaDB (tools/db-checks.py). */
public class BillingSchemaTest {

    private static String billingSection() {
        String all = SchemaInstaller.readResource(SchemaInstaller.RESOURCE);
        int at = all.indexOf("BILLING SECTION");
        assertTrue("the marker stays", at > 0);
        return all.substring(at);
    }

    @Test
    public void theBillingSectionOnlyCreatesItsTableIfMissing() {
        String section = billingSection();
        List<String> stmts = SchemaInstaller.statements(section);
        assertEquals(1, stmts.size());
        assertTrue(stmts.get(0).contains("CREATE TABLE IF NOT EXISTS `cloud`.`uos_billing_snapshot`"));
        assertTrue(stmts.get(0).contains("UNIQUE KEY `uk_uos_billing_snapshot_key` (`snapshot_key`)"));
        assertFalse("nothing destructive, so a second pass changes nothing", section.toUpperCase().contains("DROP ") || section.toUpperCase().contains("ALTER "));
        assertFalse("no seed rows that a second pass could duplicate", section.toUpperCase().contains("INSERT "));
    }

    @Test
    public void everyBillingStatementIsBoundAndOnlyWritesItsOwnTable() throws IOException {
        List<String> all = BillingSql.all();
        StringBuilder out = new StringBuilder();
        for (String s : all) {
            String u = s.toUpperCase();
            assertTrue(s, u.startsWith("SELECT ") || u.startsWith("INSERT ") || u.startsWith("UPDATE "));
            assertFalse(s, s.contains(";") || s.contains("' +") || s.contains("\" +"));
            if (!u.startsWith("SELECT ")) {
                assertTrue("writes only to uos_billing_snapshot: " + s, s.contains("`cloud`.`uos_billing_snapshot`"));
            }
            out.append(s.replace('\n', ' ')).append(";\n");
        }
        assertTrue(BillingSql.CS_DOMAIN.startsWith("SELECT "));
        assertTrue(BillingSql.CS_HALO_MAPPING.startsWith("SELECT "));
        Path p = Paths.get("target/uos-billing-statements.sql");
        Files.createDirectories(p.getParent());
        Files.write(p, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void theSkuSeedFileNamesOnePricedExternalSkuPerSize() throws IOException {
        String json = new String(Files.readAllBytes(Paths.get("tools/unifios_billing_sku_seed.json")), StandardCharsets.UTF_8);
        for (String size : new String[] {"small", "medium", "large"}) {
            assertTrue(size, json.contains("\"meter\": \"unifios.controller." + size + "\""));
        }
        assertEquals(3, json.split("\"model\": \"priced\"", -1).length - 1);
        assertEquals(3, json.split("\"source\": \"EXTERNAL\"", -1).length - 1);
        assertFalse(json.toLowerCase().contains("cloudstack"));
    }
}
