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

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Plain JDBC over {@link TransactionLegacy} (DESIGN 3.5). All times are bound and read as UTC. Never wrap {@code currentTxn()} in
 * try-with-resources: closing it rolls back the caller's transaction. This helper opens its own transaction per call.
 */
public final class FileSharesDb {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    private FileSharesDb() {
    }

    /** One result row, keyed by lower-case column label. */
    public static class Row {
        private final Map<String, Object> m;

        Row(Map<String, Object> m) {
            this.m = m;
        }

        public Object get(String col) {
            return m.get(col);
        }

        public String str(String col) {
            Object o = m.get(col);
            return o == null ? null : o.toString();
        }

        public Long lng(String col) {
            Object o = m.get(col);
            return o == null ? null : number(o).longValue();
        }

        public long lng(String col, long dflt) {
            Long v = lng(col);
            return v == null ? dflt : v;
        }

        public int integer(String col, int dflt) {
            Object o = m.get(col);
            return o == null ? dflt : number(o).intValue();
        }

        public boolean bool(String col) {
            Object o = m.get(col);
            return o != null && number(o).intValue() != 0;
        }

        /** MySQL Connector/J returns a TINYINT(1) column (the share's {@code abe}) as a Boolean, other integers as numbers. */
        private static Number number(Object o) {
            return o instanceof Boolean ? Integer.valueOf((Boolean) o ? 1 : 0) : (Number) o;
        }

        public Instant instant(String col) {
            Object o = m.get(col);
            return o == null ? null : ((Timestamp) o).toInstant();
        }
    }

    public interface Body<T> {
        T run(Connection c) throws SQLException;
    }

    public static <T> T run(Body<T> body) {
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            return body.run(txn.getConnection());
        } catch (SQLException e) {
            throw new CloudRuntimeException("File Shares store: " + e.getMessage(), e);
        }
    }

    private static void bind(PreparedStatement ps, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object p = params[i];
            if (p == null) {
                ps.setObject(i + 1, null);
            } else if (p instanceof Instant) {
                ps.setTimestamp(i + 1, Timestamp.from((Instant) p), Calendar.getInstance(UTC));
            } else if (p instanceof java.util.Date) {
                ps.setTimestamp(i + 1, new Timestamp(((java.util.Date) p).getTime()), Calendar.getInstance(UTC));
            } else if (p instanceof Boolean) {
                ps.setInt(i + 1, (Boolean) p ? 1 : 0);
            } else if (p instanceof Enum) {
                ps.setString(i + 1, ((Enum<?>) p).name());
            } else {
                ps.setObject(i + 1, p);
            }
        }
    }

    public static List<Row> query(String sql, Object... params) {
        return run(c -> {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                bind(ps, params);
                try (ResultSet rs = ps.executeQuery()) {
                    ResultSetMetaData md = rs.getMetaData();
                    List<Row> out = new ArrayList<>();
                    while (rs.next()) {
                        Map<String, Object> m = new HashMap<>();
                        for (int i = 1; i <= md.getColumnCount(); i++) {
                            int t = md.getColumnType(i);
                            Object v = (t == java.sql.Types.TIMESTAMP || t == java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                                    ? rs.getTimestamp(i, Calendar.getInstance(UTC)) : rs.getObject(i);
                            m.put(md.getColumnLabel(i).toLowerCase(), v);
                        }
                        out.add(new Row(m));
                    }
                    return out;
                }
            }
        });
    }

    public static Row queryOne(String sql, Object... params) {
        List<Row> r = query(sql, params);
        return r.isEmpty() ? null : r.get(0);
    }

    public static int update(String sql, Object... params) {
        return run(c -> {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                bind(ps, params);
                return ps.executeUpdate();
            }
        });
    }

    /** Inserts and returns the generated id. */
    public static long insert(String sql, Object... params) {
        return run(c -> {
            try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                bind(ps, params);
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    return rs.next() ? rs.getLong(1) : 0L;
                }
            }
        });
    }

    /** True when the table exists in the {@code cloud} schema. Tables of lanes that have not landed may not exist yet. */
    public static boolean tableExists(String table) {
        Row r = queryOne("SELECT COUNT(*) AS n FROM information_schema.TABLES WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME = ?", table);
        return r != null && r.lng("n", 0) > 0;
    }
}
