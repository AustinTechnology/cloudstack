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
package org.apache.cloudstack.recoverylabs.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Applies the plugin-owned, idempotent schema files (DESIGN 2.2, P16) at start-up, in file-name order. Core owns {@code 10-core.sql}; every lane
 * replaces its own file. Nothing goes into the CloudStack upgrade SQL.
 */
public final class SchemaInstaller {
    private static final Logger LOG = LogManager.getLogger(SchemaInstaller.class);
    private static final String BASE = "/org/apache/cloudstack/recoverylabs/schema/";
    /** Fixed order; core first. A lane's file may be empty (comment only) until the lane lands. */
    public static final String[] FILES = {"10-core.sql", "20-restore.sql", "30-sandbox.sql", "40-evidence.sql", "50-schedule.sql", "60-report.sql",
        "70-billing.sql", "80-failover.sql"};

    private SchemaInstaller() {
    }

    public static void installAll() {
        for (String file : FILES) {
            String sql = readResource(resourceOf(file));
            if (sql == null) {
                if ("10-core.sql".equals(file)) {
                    throw new CloudRuntimeException("Missing Recovery Labs core schema resource");
                }
                continue;
            }
            apply(file, sql);
        }
    }

    public static String resourceOf(String file) {
        return BASE + file;
    }

    public static String readResource(String name) {
        try (InputStream in = SchemaInstaller.class.getResourceAsStream(name)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CloudRuntimeException("Cannot read " + name, e);
        }
    }

    /** Splits a schema file into statements (whole-line comments dropped, split on a semicolon). Visible for tests. */
    public static List<String> statements(String sql) {
        StringBuilder clean = new StringBuilder();
        for (String line : sql.split("\n")) {
            if (!line.trim().startsWith("--")) {
                clean.append(line).append('\n');
            }
        }
        List<String> out = new ArrayList<>();
        for (String s : clean.toString().split(";")) {
            if (StringUtils.isNotBlank(s)) {
                out.add(s);
            }
        }
        return out;
    }

    private static void apply(String file, String sql) {
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            Connection conn = txn.getConnection();
            int n = 0;
            for (String stmt : statements(sql)) {
                try (Statement s = conn.createStatement()) {
                    s.execute(stmt);
                    n++;
                }
            }
            LOG.debug("Recovery Labs schema {}: {} statements applied", file, n);
        } catch (Exception e) {
            throw new CloudRuntimeException("Cannot apply the Recovery Labs schema " + file + ": " + e.getMessage(), e);
        }
    }

    /** Adds a column to a {@code cloud} table when {@code information_schema} does not list it (MySQL has no ADD COLUMN IF NOT EXISTS). For lanes. */
    public static void addColumnIfMissing(String table, String column, String ddl) {
        if (!table.matches("[A-Za-z0-9_]+") || !column.matches("[A-Za-z0-9_]+")) {
            throw new IllegalArgumentException("Bad table or column name");
        }
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            Connection conn = txn.getConnection();
            boolean present;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
                ps.setString(1, table);
                ps.setString(2, column);
                try (ResultSet rs = ps.executeQuery()) {
                    present = rs.next() && rs.getInt(1) > 0;
                }
            }
            if (!present) {
                try (Statement s = conn.createStatement()) {
                    s.execute("ALTER TABLE `cloud`.`" + table + "` ADD COLUMN `" + column + "` " + ddl);
                }
            }
        } catch (Exception e) {
            throw new CloudRuntimeException("Cannot add column " + table + "." + column + ": " + e.getMessage(), e);
        }
    }
}
