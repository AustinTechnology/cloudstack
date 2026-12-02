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
package org.apache.cloudstack.recoverylabs.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/**
 * The schema files (DESIGN 2.2). Core asserts only that each lane's file exists and that every statement is idempotent. It never asserts that a
 * lane's file is empty: each lane replaces its own file, and a test like that would break in every lane's branch.
 */
public class SchemaFilesTest {

    @Test
    public void everyFileExistsAndEveryStatementIsIdempotent() {
        assertEquals(8, SchemaInstaller.FILES.length);
        for (String file : SchemaInstaller.FILES) {
            String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf(file));
            assertNotNull(file + " is on the classpath", sql);
            for (String stmt : SchemaInstaller.statements(sql)) {
                String s = stmt.trim().replaceAll("\\s+", " ");
                assertTrue(file + ": " + s, s.startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`rl_"));
                assertEquals(file + ": balanced parentheses", count(s, '('), count(s, ')'));
            }
        }
    }

    @Test
    public void coreOwnsItsNineTablesAndNothingElse() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("10-core.sql"));
        List<String> expected = java.util.Arrays.asList("rl_source", "rl_lab", "rl_job", "rl_job_vm", "rl_run", "rl_run_vm", "rl_resource", "rl_history",
                "rl_alert_state");
        Matcher m = Pattern.compile("CREATE TABLE IF NOT EXISTS `cloud`.`(rl_[a-z_]+)`").matcher(sql);
        java.util.List<String> found = new java.util.ArrayList<>();
        while (m.find()) {
            found.add(m.group(1));
        }
        assertEquals(expected, found);
    }

    @Test
    public void installerAppliesTheFilesInNameOrderCoreFirst() {
        String[] sorted = SchemaInstaller.FILES.clone();
        java.util.Arrays.sort(sorted);
        assertEquals(java.util.Arrays.asList(sorted), java.util.Arrays.asList(SchemaInstaller.FILES));
        assertEquals("10-core.sql", SchemaInstaller.FILES[0]);
    }

    private static int count(String s, char c) {
        int n = 0;
        for (char x : s.toCharArray()) {
            if (x == c) {
                n++;
            }
        }
        return n;
    }
}
