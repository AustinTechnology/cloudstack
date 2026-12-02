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
package org.apache.cloudstack.recoverylabs.reports;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.recoverylabs.core.SchemaInstaller;
import org.junit.Test;

/** This lane's schema file and the SQL its store and readers send. It says nothing about any other lane's file. */
public class SchemaReportTest {
    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static final String MAIN = "src/main/java/org/apache/cloudstack/recoverylabs/reports/";

    @Test
    public void theSchemaFileHasRlReportAndIsIdempotent() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("60-report.sql"));
        assertNotNull(sql);
        List<String> stmts = SchemaInstaller.statements(sql);
        assertEquals(1, stmts.size());
        String s = stmts.get(0);
        assertTrue(s, s.trim().startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`rl_report`"));
        assertFalse("no foreign keys into another lane's tables", s.toUpperCase().contains("FOREIGN KEY") || s.toUpperCase().contains("REFERENCES"));
        assertTrue("two management servers cannot write one scheduled month twice", s.contains("UNIQUE KEY `uk_rl_report_sched` (`sched_key`)"));
        assertTrue("a report is bigger than a TEXT column", s.contains("`body` mediumtext NOT NULL"));
        for (String col : new String[] {"kind", "domain_id", "halo_client_id", "run_id", "period", "object_key", "sha256", "generated", "halo_note_state"}) {
            assertTrue(col, s.contains("`" + col + "`"));
        }
        assertEquals("a statement is not cut by a semicolon in a comment", 1, s.split("CREATE TABLE").length - 1);
    }

    @Test
    public void theStoreWritesOnlyRlReport() throws IOException {
        String src = read(MAIN + "JdbcReportStore.java");
        Matcher m = Pattern.compile("(INSERT INTO|UPDATE|DELETE FROM) cloud\\.([a-z_]+)").matcher(src);
        Set<String> written = new HashSet<>();
        while (m.find()) {
            written.add(m.group(2));
        }
        assertEquals(new HashSet<>(Arrays.asList("rl_report")), written);
        Matcher r = Pattern.compile("(?:FROM|JOIN) cloud\\.([a-z_]+)").matcher(src);
        while (r.find()) {
            assertEquals("rl_report", r.group(1));
        }
    }

    @Test
    public void theReadersOfOtherLanesAndHaloTablesNeverWrite() throws IOException {
        for (String f : new String[] {"JdbcEvidenceIndex.java", "CloudNames.java"}) {
            String src = read(MAIN + f);
            assertFalse(f, src.contains("INSERT INTO") || src.contains("UPDATE cloud.") || src.contains("DELETE FROM") || src.contains("CREATE TABLE"));
        }
        String ev = read(MAIN + "JdbcEvidenceIndex.java");
        Matcher m = Pattern.compile("FROM cloud\\.([a-z_]+)").matcher(ev);
        Set<String> read = new HashSet<>();
        while (m.find()) {
            read.add(m.group(1));
        }
        assertEquals(new HashSet<>(Arrays.asList("rl_evidence", "rl_worker")), read);
    }
}
