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
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.halopsa.core.schema.SchemaInstaller;
import org.junit.Test;

/**
 * The billing schema can be applied again and again: every statement is a CREATE IF NOT EXISTS or a MODIFY to a full definition, and each MODIFY states
 * the same enum as the CREATE of that column (so a fresh install and an upgraded one end up identical). The statements were also run twice against a real
 * MySQL during development (see DESIGN section 19).
 */
public class SchemaTest {

    private static List<String> statements() throws Exception {
        try (InputStream in = SchemaTest.class.getResourceAsStream("/org/apache/cloudstack/halopsa/schema/halopsa-billing.sql")) {
            return SchemaInstaller.statements(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    public void everyStatementIsRepeatable() throws Exception {
        for (String s : statements()) {
            String t = s.trim();
            assertTrue(t, t.startsWith("CREATE TABLE IF NOT EXISTS ") || t.matches("(?s)ALTER TABLE `cloud`\\.`[a-z_]+` MODIFY `[a-z_]+` enum\\(.*\\) NOT NULL"));
        }
    }

    @Test
    public void eachModifyMatchesTheCreateOfItsColumn() throws Exception {
        List<String> all = statements();
        Pattern modify = Pattern.compile("(?s)ALTER TABLE `cloud`\\.`([a-z_]+)` MODIFY `([a-z_]+)` (enum\\([^)]*\\)) NOT NULL");
        int checked = 0;
        for (String s : all) {
            Matcher m = modify.matcher(s.trim());
            if (!m.matches()) {
                continue;
            }
            String create = null;
            for (String c : all) {
                if (c.contains("CREATE TABLE IF NOT EXISTS `cloud`.`" + m.group(1) + "`")) {
                    create = c;
                }
            }
            Matcher col = Pattern.compile("`" + m.group(2) + "` (enum\\([^)]*\\)) NOT NULL").matcher(create);
            assertTrue(m.group(1) + "." + m.group(2), col.find());
            assertEquals(m.group(1) + "." + m.group(2), col.group(1), m.group(3));
            checked++;
        }
        assertEquals(4, checked);
    }

    @Test
    public void theNewValuesAreInTheSchema() throws Exception {
        String sql = String.join(";", statements());
        for (String v : new String[] {"'priced'", "'EXTERNAL'", "'blocked'", "`proposed_price`", "`last_written_price`", "`snapshot_key`", "`domain_ids`"}) {
            assertTrue(v, sql.contains(v));
        }
    }
}
