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
package org.apache.cloudstack.recoverylabs.schedule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.recoverylabs.core.SchemaInstaller;
import org.junit.Test;

/** This lane's schema file and the SQL its store sends. It says nothing about any other lane's file. */
public class SchemaScheduleTest {
    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    @Test
    public void theSchemaFileHasTheOneTableAndIsIdempotent() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("50-schedule.sql"));
        assertNotNull(sql);
        List<String> stmts = SchemaInstaller.statements(sql);
        assertEquals(1, stmts.size());
        String s = stmts.get(0);
        assertTrue(s, s.trim().startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`rl_schedule`"));
        assertFalse("no foreign keys into another lane's tables", s.toUpperCase().contains("FOREIGN KEY") || s.toUpperCase().contains("REFERENCES"));
        assertTrue(s.contains("UNIQUE KEY `uk_rl_schedule_uuid` (`uuid`)"));
        assertTrue("the due scan is indexed", s.contains("KEY `idx_rl_schedule_due` (`state`, `next_fire`)"));
        assertTrue(s.contains("`cron` varchar(128) NOT NULL"));
        assertFalse("no semicolon inside a comment or literal", sql.replaceAll("(?m)^--.*$", "").replaceAll(";\\s*$", "").contains(";"));
    }

    @Test
    public void theStoreWritesOnlyRlScheduleAndEveryStatementIsAQConstant() throws IOException {
        String src = read("src/main/java/org/apache/cloudstack/recoverylabs/schedule/JdbcScheduleStore.java");
        Matcher m = Pattern.compile("cloud\\.([a-z_]+)").matcher(src);
        Set<String> tables = new HashSet<>();
        while (m.find()) {
            tables.add(m.group(1));
        }
        assertEquals("only this lane's table", java.util.Collections.singleton("rl_schedule"), tables);
        assertFalse("every statement is a Q_ constant, so sql_audit_schedule.py sees it", Pattern.compile("RlDb\\.(query|queryOne|update|insert)\\(\"").matcher(src).find());
        Matcher q = Pattern.compile("static final String (Q_\\w+) =").matcher(src);
        int n = 0;
        while (q.find()) {
            n++;
        }
        assertEquals(11, n);
    }

    @Test
    public void theTickOwnedColumnsAreNeverInTheEditStatement() throws IOException {
        String src = read("src/main/java/org/apache/cloudstack/recoverylabs/schedule/JdbcScheduleStore.java");
        Matcher m = Pattern.compile("Q_EDIT = \"([^\"]*)\"").matcher(src);
        assertTrue(m.find());
        for (String col : new String[] {"pending", "last_run_id", "no_capacity_skips", "last_fire"}) {
            assertFalse("an edit must not write " + col, m.group(1).contains(col));
        }
    }
}
