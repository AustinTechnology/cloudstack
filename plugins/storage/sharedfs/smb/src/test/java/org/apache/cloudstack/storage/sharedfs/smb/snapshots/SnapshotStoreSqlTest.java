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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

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
 * Same audit as the core's StoreSqlTest, for the snapshot store: every statement has one placeholder per parameter and is qualified with the cloud
 * schema. With {@code -Dfileshares.snapshots.sqlout=<file>} the statements are written out for the EXPLAIN replay on a real MariaDB.
 */
public class SnapshotStoreSqlTest {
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

    private void exerciseTheStore() {
        SnapshotStore store = new SnapshotStore();
        store.insert(1, "@GMT-2026.12.02-00.00.00", FileSnapshot.MANUAL, "note", 2L);
        store.findByUuid("u");
        store.findById(3);
        store.list(1, null, null, 0, 10);
        store.list(1, "u", "manual", 5, 10);
        store.count(1, null, null);
        store.count(1, "u", "scheduled");
        store.countLive(1);
        store.setState(3, FileSnapshot.READY);
        store.remove(3);
        store.clearFailed(1);
        store.consecutiveScheduledFailures(1);
        store.readyScheduled(1);
        store.deleting(1);
        store.failStaleCreating(Instant.now());
        store.lastSuccess(1);
        store.lastScheduledAttempts();
        store.purgeRemoved();
        store.policy(1);
        store.savePolicy(1, SnapshotPolicy.defaults(), 2L);
        store.candidates();
        store.findShare("share-uuid");
    }

    @Test
    public void everyStatementHasOnePlaceholderPerParameterAndOnlyTouchesTheCloudSchema() throws IOException {
        try (MockedStatic<FileSharesDb> db = Mockito.mockStatic(FileSharesDb.class, invocation -> {
            String method = invocation.getMethod().getName();
            if (!"query".equals(method) && !"queryOne".equals(method) && !"update".equals(method) && !"insert".equals(method)) {
                return null;
            }
            record(invocation.getArguments());
            return "query".equals(method) ? new ArrayList<>() : "update".equals(method) ? (Object) 0 : "insert".equals(method) ? (Object) 1L : null;
        })) {
            exerciseTheStore();
            assertTrue(db != null);
        }
        assertEquals("statements recorded", 23, recorded.size());
        StringBuilder out = new StringBuilder();
        for (Recorded r : recorded) {
            long marks = r.sql.chars().filter(c -> c == '?').count();
            assertEquals(r.sql, marks, r.params.length);
            assertTrue(r.sql, r.sql.contains("cloud.fileshare_"));
            assertFalse("no unqualified or foreign tables: " + r.sql, r.sql.matches("(?s).*\\b(FROM|JOIN|INTO|UPDATE)\\s+(?!cloud\\.)\\w+.*"));
            out.append(r.sql.replace('\n', ' ')).append('\t');
            for (Object p : r.params) {
                out.append(p == null ? "null" : p instanceof Instant ? "ts" : p instanceof Number ? "n" : "s").append(',');
            }
            out.append('\n');
        }
        String target = System.getProperty("fileshares.snapshots.sqlout");
        if (target != null) {
            Files.write(Paths.get(target), out.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
}
