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
package org.apache.cloudstack.storage.sharedfs.smb.identity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesDb;
import org.apache.cloudstack.storage.sharedfs.smb.core.SchemaInstaller;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * Runs every {@link DirectoryStore} method against a recording stand-in for {@link FileSharesDb}: one placeholder per parameter and only
 * the cloud schema. With {@code -Dfileshares.identity.sqlout=<file>} the statements are written out (statement, tab, one type letter per
 * parameter) for the integration card's EXPLAIN audit on a real MariaDB.
 */
public class DirectoryStoreSqlTest {
    private static final class Recorded {
        final String sql;
        final Object[] params;

        Recorded(String sql, Object[] params) {
            this.sql = sql;
            this.params = params;
        }
    }

    private final List<Recorded> recorded = new ArrayList<>();

    private void record(Object[] args) {
        Object[] params = args.length > 1 ? Arrays.copyOfRange(args, 1, args.length) : new Object[0];
        if (args.length == 2 && args[1] instanceof Object[]) {
            params = (Object[]) args[1];
        }
        recorded.add(new Recorded((String) args[0], params));
    }

    @Test
    public void everyStatementHasOnePlaceholderPerParameterAndOnlyTouchesTheDirectoryTable() throws IOException {
        try (MockedStatic<FileSharesDb> db = Mockito.mockStatic(FileSharesDb.class, invocation -> {
            String method = invocation.getMethod().getName();
            if (!"query".equals(method) && !"queryOne".equals(method) && !"update".equals(method) && !"insert".equals(method)) {
                return null;
            }
            record(invocation.getArguments());
            return "query".equals(method) ? new ArrayList<>() : "update".equals(method) ? (Object) 0 : "insert".equals(method) ? (Object) 1L : null;
        })) {
            DirectoryStore store = new DirectoryStore();
            store.find(1);
            store.adminGroup(1);
            store.setAdminGroup(1, "G");
            store.saveTest(1, "{}");
            store.clear(1);
            assertTrue(db != null);
        }
        assertEquals(5, recorded.size());
        StringBuilder out = new StringBuilder();
        for (Recorded r : recorded) {
            long marks = r.sql.chars().filter(c -> c == '?').count();
            assertEquals(r.sql, marks, r.params.length);
            assertTrue(r.sql, r.sql.contains("cloud.fileshare_directory"));
            assertFalse("no unqualified or foreign tables: " + r.sql, r.sql.matches("(?s).*(?<!KEY )\\b(FROM|JOIN|INTO|UPDATE)\\s+(?!cloud\\.)\\w+.*"));
            out.append(r.sql.replace('\n', ' ')).append('\t');
            for (Object p : r.params) {
                out.append(p == null ? "null" : p instanceof Instant ? "ts" : p instanceof Number ? "n" : "s").append(',');
            }
            out.append('\n');
        }
        String target = System.getProperty("fileshares.identity.sqlout");
        if (target != null) {
            Files.write(Paths.get(target), out.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void theSchemaFileIsIdempotentAndHasNoCredentialColumn() {
        String sql = SchemaInstaller.readResource(SchemaInstaller.resourceOf("identity"));
        assertTrue(sql != null);
        List<String> statements = SchemaInstaller.statements(sql);
        assertEquals(1, statements.size());
        String s = statements.get(0);
        assertTrue(s.contains("CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_directory`"));
        assertTrue(s.contains("UNIQUE KEY `uc_fileshare_directory__server` (`server_id`)"));
        assertTrue(s.contains("`uuid` varchar(40) NOT NULL"));
        assertFalse(s.toUpperCase().contains("DROP "));
        assertFalse(s.toLowerCase().contains("password"));
        assertFalse(s.toLowerCase().contains("secret"));
    }
}
