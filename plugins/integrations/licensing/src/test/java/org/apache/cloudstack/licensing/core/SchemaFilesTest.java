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
package org.apache.cloudstack.licensing.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

/**
 * Core asserts only that every area's schema file exists and is idempotent (plain CREATE TABLE IF NOT EXISTS statements). It does not assert that a lane's
 * file is empty, so a lane filling its file never breaks a core test.
 */
public class SchemaFilesTest {

    @Test
    public void everyAreaFileExistsAndOnlyCreatesIfMissing() {
        assertEquals(5, SchemaInstaller.AREAS.length);
        for (String area : SchemaInstaller.AREAS) {
            String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf(area));
            assertNotNull("missing schema file for " + area, sql);
            for (String stmt : SchemaInstaller.statements(sql)) {
                assertTrue(area + ": " + stmt.trim(), stmt.trim().startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`spla_"));
            }
        }
    }

    @Test
    public void coreOwnsItsSevenTablesPlusTheDayRegister() {
        List<String> stmts = SchemaInstaller.statements(SchemaInstaller.readResource(SchemaInstaller.resourceOf("core")));
        String all = String.join("\n", stmts);
        for (String t : new String[] {"spla_product", "spla_assignment", "spla_vm_day", "spla_vm_host_day", "spla_unit_day", "spla_domain_day", "spla_history", "spla_day"}) {
            assertTrue(t, all.contains("`cloud`.`" + t + "`"));
        }
        assertEquals(8, stmts.size());
    }
}
