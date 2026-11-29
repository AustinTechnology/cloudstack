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
package org.apache.cloudstack.voice.rating;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.apache.cloudstack.voice.core.SchemaInstaller;
import org.junit.Test;

/** The shape of {@code voice-rating.sql} (core's own file-shape test still expects every lane file to be an empty placeholder). */
public class RatingSchemaTest {

    @Test
    public void everyStatementIsAnIdempotentCreateOrAGuardedSeedInsert() {
        List<String> stmts = SchemaInstaller.statements(SchemaInstaller.readResource(SchemaInstaller.resourceOf("rating")));
        int tables = 0;
        int seeds = 0;
        for (String s : stmts) {
            String t = s.trim();
            String lower = t.toLowerCase();
            assertFalse(t, lower.contains("drop ") || lower.contains("alter ") || lower.contains("truncate ") || lower.contains("delete "));
            assertFalse("a backslash in a literal would be eaten by MariaDB: " + t, t.contains("\\"));
            if (t.startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`voice_")) {
                tables++;
            } else {
                assertTrue(t, t.startsWith("INSERT INTO `cloud`.`voice_") && t.contains("WHERE") && t.contains("NOT EXISTS"));
                seeds++;
            }
        }
        assertEquals(6, tables);
        assertEquals(4, seeds);
        String all = String.join("\n", stmts);
        for (String table : new String[] {"voice_offering", "voice_offering_rate", "voice_offering_did_price", "voice_offering_domain", "voice_trunk_offering", "voice_category_rule"}) {
            assertTrue(table, all.contains("`" + table + "`"));
        }
        assertFalse("Local was dropped by D21", all.contains("'local'"));
    }
}
