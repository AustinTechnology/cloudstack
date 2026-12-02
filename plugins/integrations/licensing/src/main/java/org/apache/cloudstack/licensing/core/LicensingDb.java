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
package org.apache.cloudstack.licensing.core;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Plain JDBC over {@link TransactionLegacy}. Instants are bound and read as UTC, a {@link LocalDate} binds as a DATE (a GMT day). Never wrap
 * {@code currentTxn()} in try-with-resources: closing it rolls back the caller's transaction. Each call opens its own transaction;
 * {@link #transaction} groups several statements.
 */
public final class LicensingDb {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    private LicensingDb() {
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
            return o == null ? null : ((Number) o).longValue();
        }

        public long lng(String col, long dflt) {
            Long v = lng(col);
            return v == null ? dflt : v;
        }

        public Integer integer(String col) {
            Object o = m.get(col);
            return o == null ? null : ((Number) o).intValue();
        }

        public int integer(String col, int dflt) {
            Integer v = integer(col);
            return v == null ? dflt : v;
        }

        public boolean bool(String col) {
            Object o = m.get(col);
            return o != null && ((Number) o).intValue() != 0;
        }

        public BigDecimal dec(String col) {
            Object o = m.get(col);
            return o == null ? null : (o instanceof BigDecimal ? (BigDecimal) o : new BigDecimal(o.toString()));
        }

        public Instant instant(String col) {
            Object o = m.get(col);
            return o == null ? null : ((Timestamp) o).toInstant();
        }

        public LocalDate date(String col) {
            Object o = m.get(col);
            return o == null ? null : LocalDate.parse(o.toString().substring(0, 10));
        }
    }

    public interface Body<T> {
        T run(Connection c) throws SQLException;
    }

    /** Runs the body on one connection (auto-commit). */
    public static <T> T run(Body<T> body) {
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            return body.run(txn.getConnection());
        } catch (SQLException e) {
            throw new CloudRuntimeException("Licensing store: " + e.getMessage(), e);
        }
    }

    /** Runs the body in one database transaction: commit on return, roll back on any exception. */
    public static <T> T transaction(Body<T> body) {
        return run(c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                T out = body.run(c);
                c.commit();
                return out;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        });
    }

    static void bind(PreparedStatement ps, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object p = params[i];
            if (p == null) {
                ps.setObject(i + 1, null);
            } else if (p instanceof Instant) {
                ps.setTimestamp(i + 1, Timestamp.from((Instant) p), Calendar.getInstance(UTC));
            } else if (p instanceof LocalDate) {
                ps.setString(i + 1, p.toString());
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

    public static List<Row> query(Connection c, String sql, Object... params) throws SQLException {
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
    }

    public static int update(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            return ps.executeUpdate();
        }
    }

    public static long insert(Connection c, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(ps, params);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    public static List<Row> query(String sql, Object... params) {
        return run(c -> query(c, sql, params));
    }

    public static Row queryOne(String sql, Object... params) {
        List<Row> r = query(sql, params);
        return r.isEmpty() ? null : r.get(0);
    }

    public static int update(String sql, Object... params) {
        return run(c -> update(c, sql, params));
    }

    /** Inserts and returns the generated id. */
    public static long insert(String sql, Object... params) {
        return run(c -> insert(c, sql, params));
    }
}
