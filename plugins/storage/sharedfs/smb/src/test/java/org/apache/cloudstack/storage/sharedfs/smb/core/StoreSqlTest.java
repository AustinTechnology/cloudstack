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
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * Runs every store method against a recording stand-in for {@link FileSharesDb} and checks each statement: one placeholder per parameter and
 * only the cloud schema. With {@code -Dfileshares.sqlout=<file>} the statements are also written out (one JSON-ish line each) so the integration
 * card's EXPLAIN audit can replay them on a real MariaDB with typed literals, which is how the playbook wants SQL checked.
 */
public class StoreSqlTest {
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

    private void exerciseEveryStore() {
        FileServerStore servers = new FileServerStore();
        FileServer s = new FileServer();
        s.sharedFsId = 1;
        s.flavor = "samba";
        s.hostname = "FS01";
        s.ipMode = "dhcp";
        servers.insert(s);
        servers.findBySharedFs(1);
        servers.findById(2);
        servers.hostnameInUse(3, "FS01");
        servers.list(null, null, null, null, 0, 10);
        servers.list(List.of(5L, 6L), 7L, "fs", 8L, 20, 10);
        servers.list(List.of(), null, null, null, 0, 10);
        servers.count(null, null, null, null);
        servers.count(List.of(5L), 7L, "fs", 8L);
        servers.updateStatus(1, "ok", "1", 10L, 5L, "joined", "{}");
        servers.updateSettings(1, "10.0.0.1", "10.0.0.0/24");
        servers.updateDirectory(1, "joined", "corp.example", "CORP", "OU=Files", "fs01.corp.example");
        servers.markRemoved(1);

        JobStore jobs = new JobStore();
        JobStore.Job j = jobs.start(1, "join", "{\"password\":\"x\"}", 2L, "secret");
        jobs.start(1, "apply", "{}", null, null);
        jobs.secretOf(3);
        jobs.finish(3, JobStore.COMPLETED, "{}");
        jobs.hasRunning(1);
        jobs.list(1, null, 0, 10);
        jobs.list(1, "Running", 0, 10);
        jobs.count(1, null);
        jobs.count(1, "Failed");
        jobs.sweep(600);
        jobs.sweep(600, FileSharesConfig.RESTORE_JOB_KIND, 14400);
        assertEquals("Running", j.state);

        HistoryStore history = new HistoryStore();
        history.record(1, null, "SERVER.CREATE", "created", 2L);
        history.record(1, 9L, "SHARE.CREATE", "created", null);
        history.list(1, null, 0, 10);
        history.list(1, 9L, 0, 10);
        history.count(1, null);
        history.count(1, 9L);
    }

    @Test
    public void restoreJobsTimeOutOnTheirOwnLongerClock() {
        try (MockedStatic<FileSharesDb> db = Mockito.mockStatic(FileSharesDb.class, invocation -> {
            record(invocation.getArguments());
            return 0;
        })) {
            new JobStore().sweep(600, FileSharesConfig.RESTORE_JOB_KIND, 14400);
            assertTrue(db != null);
        }
        Instant now = Instant.now();
        assertEquals(3, recorded.size());
        assertEquals(JobStore.Q_TIME_OUT_OTHER_KINDS, recorded.get(1).sql);
        assertEquals(FileSharesConfig.RESTORE_JOB_KIND, recorded.get(1).params[1]);
        long otherAge = now.getEpochSecond() - ((Instant) recorded.get(1).params[2]).getEpochSecond();
        assertTrue("other kinds: " + otherAge, otherAge >= 660 && otherAge < 670);
        assertEquals(JobStore.Q_TIME_OUT_KIND, recorded.get(2).sql);
        assertEquals(FileSharesConfig.RESTORE_JOB_KIND, recorded.get(2).params[1]);
        long restoreAge = now.getEpochSecond() - ((Instant) recorded.get(2).params[2]).getEpochSecond();
        assertTrue("restores: " + restoreAge, restoreAge >= 14460 && restoreAge < 14470);
    }

    @Test
    public void everyStatementHasOnePlaceholderPerParameterAndOnlyTouchesTheFileSharesTablesAndTheirJoin() throws IOException {
        try (MockedStatic<FileSharesDb> db = Mockito.mockStatic(FileSharesDb.class, invocation -> {
            String method = invocation.getMethod().getName();
            if (!"query".equals(method) && !"queryOne".equals(method) && !"update".equals(method) && !"insert".equals(method)) {
                return null;
            }
            record(invocation.getArguments());
            return "query".equals(method) ? new ArrayList<>() : "update".equals(method) ? (Object) 0 : "insert".equals(method) ? (Object) 1L : null;
        })) {
            exerciseEveryStore();
            assertTrue(db != null);
        }
        assertTrue("statements recorded: " + recorded.size(), recorded.size() >= 30);
        StringBuilder out = new StringBuilder();
        for (Recorded r : recorded) {
            long marks = r.sql.chars().filter(c -> c == '?').count();
            assertEquals(r.sql, marks, r.params.length);
            assertTrue(r.sql, r.sql.contains("cloud.fileshare_"));
            assertFalse("no unqualified or foreign tables: " + r.sql, r.sql.matches("(?s).*\\b(FROM|JOIN|INTO|UPDATE)\\s+(?!cloud\\.)\\w+.*"));
            out.append(r.sql.replace('\n', ' ')).append('\t');
            for (Object p : r.params) {
                out.append(p == null ? "null" : p instanceof Instant ? "ts" : p instanceof Number ? "n" : p instanceof Enum ? "s" : "s").append(',');
            }
            out.append('\n');
        }
        String target = System.getProperty("fileshares.sqlout");
        if (target != null) {
            Files.write(Paths.get(target), out.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
}
