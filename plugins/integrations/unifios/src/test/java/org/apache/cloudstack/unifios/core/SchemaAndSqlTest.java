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
package org.apache.cloudstack.unifios.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.junit.Test;

/**
 * The shape of {@code schema.sql} and of every statement the plugin runs. The real checks (two applications on MariaDB 10.11, EXPLAIN of every
 * statement on a CloudStack schema) are run by {@code explain-audit.py}, which reads the statement list this test writes to
 * {@code target/uos-statements.sql}.
 */
public class SchemaAndSqlTest {

    private static List<String> schema() {
        return SchemaInstaller.statements(SchemaInstaller.readResource(SchemaInstaller.RESOURCE));
    }

    @Test
    public void everySchemaStatementIsRepeatable() {
        int tables = 0;
        int seeds = 0;
        for (String s : schema()) {
            String t = s.trim();
            String lower = t.toLowerCase();
            assertFalse(t, lower.contains("drop ") || lower.contains("truncate ") || lower.contains("delete "));
            assertFalse("a backslash in a literal would be eaten by MariaDB: " + t, t.contains("\\"));
            if (t.startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`uos_")) {
                tables++;
            } else {
                assertTrue(t, t.startsWith("INSERT INTO `cloud`.`uos_") && t.contains("NOT EXISTS"));
                seeds++;
            }
        }
        assertEquals(10, tables); // nine core tables and the billing lane's uos_billing_snapshot
        assertEquals(1, seeds);
    }

    @Test
    public void everyDesignedCoreTableIsThere() {
        String all = String.join("\n", schema());
        for (String table : new String[] {"uos_cluster", "uos_offering", "uos_offering_domain", "uos_controller", "uos_stun_port", "uos_controller_event",
            "uos_controller_retention", "uos_backup_upload", "uos_backup_chunk"}) {
            assertTrue(table, all.contains("`" + table + "`"));
        }
        assertTrue("one unique index enforces a controller name across domains", all.contains("UNIQUE KEY `uk_uos_controller_active_name` (`active_name`)"));
        assertTrue("the SA token column exists and is only a ciphertext", all.contains("`sa_token_enc` text"));
    }

    @Test
    public void theSeedOfferingsCarryTheApprovedSizesAndPrices() {
        String seed = null;
        for (String st : schema()) {
            if (st.contains("INSERT INTO `cloud`.`uos_offering`")) {
                seed = st;
            }
        }
        for (String v : new String[] {"'Small'", "'Medium'", "'Large'", "20.000000", "30.000000", "40.000000", "2048", "3072", "4096", "20 AS volume_gb", "80"}) {
            assertTrue(v, seed.contains(v));
        }
    }

    @Test
    public void theFileHasABillingSectionMarkerForTheBillingLane() {
        assertTrue(SchemaInstaller.readResource(SchemaInstaller.RESOURCE).contains("BILLING SECTION"));
    }

    @Test
    public void everyStatementUsesBoundParametersOnly() throws IOException {
        List<String> all = Sql.all();
        assertTrue(all.size() > 80);
        StringBuilder out = new StringBuilder();
        for (String s : all) {
            String u = s.toUpperCase();
            assertTrue(s, u.startsWith("SELECT ") || u.startsWith("INSERT ") || u.startsWith("UPDATE ") || u.startsWith("DELETE "));
            assertFalse("no statement separator: " + s, s.contains(";"));
            assertFalse("no inline string concatenation of values: " + s, s.contains("' +") || s.contains("\" +"));
            out.append(s.replace('\n', ' ')).append(";\n");
        }
        Path p = Paths.get("target/uos-statements.sql");
        Files.createDirectories(p.getParent());
        Files.write(p, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void statementsThatReadCloudStackTablesAreReadOnly() {
        for (String s : new String[] {Sql.CS_IP, Sql.CS_NETWORK, Sql.CS_VPC_CIDR, Sql.CS_DOMAIN, Sql.CS_ACCOUNT_NAME, Sql.CS_PF_ON_IP, Sql.CS_PF_BY_ID, Sql.CS_NODE_VMS,
            Sql.CS_VOLUME_PRESENT, Sql.CS_ACL_UDP, Sql.CS_USER_NAME, Sql.CS_K8S, Sql.CS_HALO_MAPPED}) {
            assertTrue(s, s.startsWith("SELECT "));
        }
    }

    @Test
    public void everyWriteIsToAnUosTable() {
        for (String s : Sql.all()) {
            if (s.startsWith("INSERT") || s.startsWith("UPDATE") || s.startsWith("DELETE")) {
                assertTrue(s, s.contains("`cloud`.`uos_"));
            }
        }
    }
}
