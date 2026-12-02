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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

public class SchemaInstallerTest {
    private static final Pattern CREATE = Pattern.compile("^\\s*CREATE TABLE IF NOT EXISTS `cloud`\\.`fileshare_[a-z_]+` \\(", Pattern.DOTALL);

    @Test
    public void everySchemaFilePresentIsIdempotentCreateTableOnly() {
        int files = 0;
        for (String area : SchemaInstaller.AREAS) {
            String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf(area));
            if (sql == null) {
                assertFalse("core must exist", "core".equals(area));
                continue;
            }
            files++;
            for (String stmt : SchemaInstaller.statements(sql)) {
                assertTrue(area + ": " + stmt, CREATE.matcher(stmt).find());
                assertFalse(stmt, stmt.toUpperCase().contains("DROP "));
                assertFalse(stmt, stmt.contains("`cloud`.`fileshare_`"));
            }
        }
        assertTrue(files >= 1);
    }

    @Test
    public void coreCreatesTheThreeCoreTables() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("core"));
        assertNotNull(sql);
        List<String> statements = SchemaInstaller.statements(sql);
        assertEquals(3, statements.size());
        StringBuilder names = new StringBuilder();
        for (String s : statements) {
            Matcher m = Pattern.compile("`cloud`\\.`(fileshare_[a-z_]+)`").matcher(s);
            assertTrue(m.find());
            names.append(m.group(1)).append(' ');
        }
        assertEquals("fileshare_server fileshare_job fileshare_event ", names.toString());
    }

    @Test
    public void everyCoreTableHasAUuidAndTheSecretColumnIsOnlyOnJobs() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("core"));
        for (String s : SchemaInstaller.statements(sql)) {
            assertTrue(s, s.contains("`uuid` varchar(40) NOT NULL"));
            assertEquals(s, s.contains("fileshare_job"), s.contains("`secret_enc`"));
        }
    }

    @Test
    public void statementsDropsWholeLineCommentsAndSplitsOnSemicolons() {
        List<String> out = SchemaInstaller.statements("-- c\nCREATE TABLE a (x int);\n-- d\nCREATE TABLE b (y int);\n");
        assertEquals(2, out.size());
        assertFalse(out.get(0).contains("--"));
    }
}
