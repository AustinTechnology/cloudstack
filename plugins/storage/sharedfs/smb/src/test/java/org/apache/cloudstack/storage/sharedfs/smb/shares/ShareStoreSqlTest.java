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
package org.apache.cloudstack.storage.sharedfs.smb.shares;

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
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * Runs every {@link ShareStore} method against a recording stand-in for {@link FileSharesDb} and checks each statement: one placeholder per
 * parameter and only the cloud schema. With {@code -Dfileshares.shares.sqlout=<file>} the statements are written out (statement, tab, one type
 * letter per parameter) for the integration card's EXPLAIN audit on a real MariaDB.
 */
public class ShareStoreSqlTest {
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

    private void exercise() {
        ShareStore store = new ShareStore();
        FileShare s = new FileShare();
        s.serverId = 1;
        s.name = "Finance";
        s.path = "/srv/shares/Finance";
        s.description = "d";
        s.quotaBytes = 1L << 30;
        store.insert(s);
        store.findByUuid("u");
        store.findByName(1, "Finance");
        store.listForServer(1);
        store.countForServer(1);
        store.list(null, null, null, null, null, 0, 10);
        store.list(List.of(5L, 6L), 7L, 8L, "uuid", "fin", 20, 10);
        store.list(List.of(), null, null, null, null, 0, 10);
        store.count(null, null, null, null, null);
        store.count(List.of(5L), 7L, 8L, "uuid", "fin");
        store.setState(1, FileShare.READY);
        store.updateSettings(1, "d", true, null, "{}", 2);
        store.markRemoved(1);
    }

    @Test
    public void everyStatementHasOnePlaceholderPerParameterAndOnlyTouchesTheFileSharesTablesAndTheirJoins() throws IOException {
        try (MockedStatic<FileSharesDb> db = Mockito.mockStatic(FileSharesDb.class, invocation -> {
            String method = invocation.getMethod().getName();
            if (!"query".equals(method) && !"queryOne".equals(method) && !"update".equals(method) && !"insert".equals(method)) {
                return null;
            }
            record(invocation.getArguments());
            return "query".equals(method) ? new ArrayList<>() : "update".equals(method) ? (Object) 0 : "insert".equals(method) ? (Object) 1L : null;
        })) {
            exercise();
            assertTrue(db != null);
        }
        assertTrue("statements recorded: " + recorded.size(), recorded.size() >= 13);
        StringBuilder out = new StringBuilder();
        for (Recorded r : recorded) {
            long marks = r.sql.chars().filter(c -> c == '?').count();
            assertEquals(r.sql, marks, r.params.length);
            assertTrue(r.sql, r.sql.contains("cloud.fileshare_share"));
            assertFalse("no unqualified or foreign tables: " + r.sql, r.sql.matches("(?s).*\\b(FROM|JOIN|INTO|UPDATE)\\s+(?!cloud\\.)\\w+.*"));
            for (String t : new String[] {"cloud.fileshare_server", "cloud.shared_filesystem"}) {
                assertFalse(r.sql, r.sql.contains(t) && !r.sql.startsWith("SELECT"));
            }
            out.append(r.sql.replace('\n', ' ')).append('\t');
            for (Object p : r.params) {
                out.append(p == null ? "null" : p instanceof Instant ? "ts" : p instanceof Number ? "n" : "s").append(',');
            }
            out.append('\n');
        }
        String target = System.getProperty("fileshares.shares.sqlout");
        if (target != null) {
            Files.write(Paths.get(target), out.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void everyReadSkipsRemovedSharesServersAndFilesystems() {
        assertTrue(ShareStore.LIVE.contains("sh.removed IS NULL") && ShareStore.LIVE.contains("fs.removed IS NULL") && ShareStore.LIVE.contains("sf.removed IS NULL"));
    }

    @Test
    public void theSchemaFileIsIdempotentAndHasTheUniqueLiveNameKey() {
        String sql = org.apache.cloudstack.storage.sharedfs.smb.core.SchemaInstaller.readResource(org.apache.cloudstack.storage.sharedfs.smb.core.SchemaInstaller.resourceOf("shares"));
        assertTrue(sql != null);
        List<String> statements = org.apache.cloudstack.storage.sharedfs.smb.core.SchemaInstaller.statements(sql);
        assertEquals(1, statements.size());
        String s = statements.get(0);
        assertTrue(s.contains("CREATE TABLE IF NOT EXISTS `cloud`.`fileshare_share`"));
        assertTrue(s.contains("UNIQUE KEY `uc_fileshare_share__server_live_name` (`server_id`,`live_name`)"));
        assertTrue(s.contains("`uuid` varchar(40) NOT NULL"));
        assertFalse(s.toUpperCase().contains("DROP "));
    }
}
