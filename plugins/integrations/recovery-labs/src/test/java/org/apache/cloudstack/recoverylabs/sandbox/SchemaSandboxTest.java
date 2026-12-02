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
package org.apache.cloudstack.recoverylabs.sandbox;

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

/** This lane's schema file and the SQL its store and fact reader send. It says nothing about any other lane's file. */
public class SchemaSandboxTest {
    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    @Test
    public void theSchemaFileHasTheTwoTablesAndIsIdempotent() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("30-sandbox.sql"));
        assertNotNull(sql);
        List<String> stmts = SchemaInstaller.statements(sql);
        assertTrue(stmts.size() == 2);
        for (String s : stmts) {
            assertTrue(s, s.trim().startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`rl_"));
            assertFalse("no foreign keys into another lane's tables", s.toUpperCase().contains("FOREIGN KEY") || s.toUpperCase().contains("REFERENCES"));
        }
        assertTrue(sql.contains("`rl_vlan`") && sql.contains("`rl_script`"));
        assertTrue("a VLAN id is in the pool once", sql.contains("UNIQUE KEY `uk_rl_vlan_vlan` (`vlan`)"));
        assertTrue("a script version is written once", sql.contains("UNIQUE KEY `uk_rl_script_version` (`name`, `version`)"));
        assertTrue("a 64 KiB body does not fit a TEXT column", sql.contains("`body` mediumtext NOT NULL"));
    }

    @Test
    public void theStoreWritesOnlyThisLanesTablesAndReadsCoreOnesForNames() throws IOException {
        String src = read("src/main/java/org/apache/cloudstack/recoverylabs/sandbox/JdbcSandboxStore.java");
        Matcher m = Pattern.compile("(INSERT INTO|UPDATE|DELETE FROM) cloud\\.([a-z_]+)").matcher(src);
        Set<String> written = new HashSet<>();
        while (m.find()) {
            written.add(m.group(2));
        }
        assertTrue(written.toString(), written.equals(new HashSet<>(java.util.Arrays.asList("rl_vlan", "rl_script"))));
        Matcher r = Pattern.compile("(?:FROM|JOIN) cloud\\.([a-z_]+)").matcher(src);
        Set<String> read = new HashSet<>();
        while (r.find()) {
            read.add(r.group(1));
        }
        assertTrue(read.toString(), new HashSet<>(java.util.Arrays.asList("rl_vlan", "rl_script", "rl_run", "rl_job")).containsAll(read));
    }

    @Test
    public void theFactReaderOnlyReadsCloudStackTables() throws IOException {
        String src = read("src/main/java/org/apache/cloudstack/recoverylabs/sandbox/JdbcNetworkFacts.java");
        assertFalse(src.contains("INSERT INTO") || src.contains("UPDATE cloud.") || src.contains("DELETE FROM"));
    }
}
