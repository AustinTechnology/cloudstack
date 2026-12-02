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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesDb;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/** Records the health lane's statements; with {@code -Dfileshares.health.sqlout=<file>} writes them for the EXPLAIN replay on a real MariaDB. */
public class HealthStoreSqlTest {
    @Test
    public void everyStatementHasOnePlaceholderPerParameterAndOnlyReadsTheCloudSchema() throws IOException {
        List<Object[]> recorded = new ArrayList<>();
        try (MockedStatic<FileSharesDb> db = Mockito.mockStatic(FileSharesDb.class, invocation -> {
            String m = invocation.getMethod().getName();
            if (!"query".equals(m) && !"update".equals(m)) {
                return null;
            }
            Object[] a = invocation.getArguments();
            List<Object> row = new ArrayList<>();
            row.add(a[0]);
            for (int i = 1; i < a.length; i++) {
                if (a[i] instanceof Object[]) {
                    row.addAll(Arrays.asList((Object[]) a[i]));
                } else {
                    row.add(a[i]);
                }
            }
            recorded.add(row.toArray());
            return "query".equals(m) ? new ArrayList<>() : (Object) 0;
        })) {
            HealthStore s = new HealthStore();
            assertEquals(0, s.liveServers().size());
            s.markDown(3);
            assertTrue(db != null);
        }
        assertEquals(2, recorded.size());
        StringBuilder out = new StringBuilder();
        for (Object[] r : recorded) {
            String sql = (String) r[0];
            assertEquals(sql, sql.chars().filter(c -> c == '?').count(), r.length - 1);
            assertTrue(sql, sql.contains("cloud.fileshare_server"));
            assertTrue(sql, !sql.matches("(?s).*\\b(FROM|JOIN|INTO|UPDATE)\\s+(?!cloud\\.)\\w+.*"));
            out.append(sql.replace('\n', ' ')).append('\t');
            for (int i = 1; i < r.length; i++) {
                out.append("n,");
            }
            out.append('\n');
        }
        String target = System.getProperty("fileshares.health.sqlout");
        if (target != null) {
            Files.write(Paths.get(target), out.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
}
