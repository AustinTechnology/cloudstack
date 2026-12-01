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
package org.apache.cloudstack.voice.core;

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
 * Applies the plugin-owned, idempotent {@code CREATE TABLE IF NOT EXISTS cloud.voice_*} files (DESIGN 1.3). The core lane lists all seven areas;
 * each lane fills its own file. Nothing goes into the CloudStack upgrade SQL.
 */
public final class SchemaInstaller {
    private static final Logger LOG = LogManager.getLogger(SchemaInstaller.class);
    private static final String BASE = "/org/apache/cloudstack/voice/schema/voice-";
    /** Fixed order; core first. */
    public static final String[] AREAS = {"core", "numbers", "ordering", "rating", "cdr", "pbx", "phones"};

    private SchemaInstaller() {
    }

    /** Applies every schema file present on the classpath. */
    public static void installAll() {
        for (String area : AREAS) {
            String sql = readResource(BASE + area + ".sql");
            if (sql == null) {
                if ("core".equals(area)) {
                    throw new CloudRuntimeException("Missing Voice core schema resource");
                }
                continue;
            }
            apply(area, sql);
        }
        migratePbxAdminUsername();
        migrateCdrOrigin();
        migrateIpndLocations();
    }

    /** DESIGN 21.2 (P16): the structured IPND record and the CloudStack-only nbn LocID beside each emergency location; additive and re-runnable. */
    static void migrateIpndLocations() {
        String t = "voice_ipnd_location";
        addColumnIfMissing(t, "loc_id", "varchar(15) DEFAULT NULL");
        addColumnIfMissing(t, "loc_source", "varchar(16) DEFAULT NULL");
        addColumnIfMissing(t, "loc_matched_at", "datetime DEFAULT NULL");
        addColumnIfMissing(t, "loc_matched_by", "bigint unsigned DEFAULT NULL");
        addColumnIfMissing(t, "address_json", "text DEFAULT NULL");
        addColumnIfMissing(t, "contact_name", "varchar(80) DEFAULT NULL");
        addColumnIfMissing(t, "contact_number", "varchar(20) DEFAULT NULL");
        addColumnIfMissing(t, "list_code", "char(2) DEFAULT NULL");
        addColumnIfMissing(t, "carrier_updated", "datetime DEFAULT NULL");
        addColumnIfMissing(t, "upload_errors", "text DEFAULT NULL");
        addColumnIfMissing(t, "last_detail", "datetime DEFAULT NULL");
        addColumnIfMissing(t, "match_state", "varchar(16) DEFAULT NULL");
        addColumnIfMissing(t, "match_json", "mediumtext DEFAULT NULL");
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            Connection conn = txn.getConnection();
            boolean present;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME = 'voice_ipnd_location' AND INDEX_NAME = 'i_voice_ipnd_loc_id'");
                    ResultSet rs = ps.executeQuery()) {
                present = rs.next() && rs.getInt(1) > 0;
            }
            if (!present) {
                try (Statement s = conn.createStatement()) {
                    s.execute("ALTER TABLE `cloud`.`voice_ipnd_location` ADD INDEX `i_voice_ipnd_loc_id` (`loc_id`)");
                }
            }
        } catch (Exception e) {
            throw new CloudRuntimeException("Cannot index voice_ipnd_location.loc_id: " + e.getMessage(), e);
        }
    }

    /**
     * voice_cdr.origin gains 'billingrecon': call history imported from the retired billing-recon database (older than OTW's ~58 days) is tagged
     * apart from OTW's own sources. Appending an enum value is an in-place change; it runs only while the value is missing.
     */
    static void migrateCdrOrigin() {
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            Connection conn = txn.getConnection();
            String type = null;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COLUMN_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = 'cloud' AND TABLE_NAME = 'voice_cdr' AND COLUMN_NAME = 'origin'");
                    ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    type = rs.getString(1);
                }
            }
            if (type != null && !type.contains("'billingrecon'")) {
                try (Statement s = conn.createStatement()) {
                    s.execute("ALTER TABLE `cloud`.`voice_cdr` MODIFY `origin` enum('export','uninvoiced','invoice','billingrecon') NOT NULL");
                }
            }
        } catch (Exception e) {
            throw new CloudRuntimeException("Cannot extend voice_cdr.origin: " + e.getMessage(), e);
        }
    }

    /** D19: voice_pbx.admin_username. Voice-provisioned PBXs (a generated admin password is stored) were set up as "admin"; registered PBXs stay null. */
    static void migratePbxAdminUsername() {
        addColumnIfMissing("voice_pbx", "admin_username", "varchar(64) DEFAULT NULL");
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB);
                Statement s = txn.getConnection().createStatement()) {
            s.execute("UPDATE `cloud`.`voice_pbx` SET admin_username = 'admin' WHERE admin_username IS NULL AND admin_password_enc IS NOT NULL");
        } catch (Exception e) {
            throw new CloudRuntimeException("Cannot backfill voice_pbx.admin_username: " + e.getMessage(), e);
        }
    }

    public static String readResource(String name) {
        try (InputStream in = SchemaInstaller.class.getResourceAsStream(name)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new CloudRuntimeException("Cannot read " + name, e);
        }
    }

    /** Resource name of an area's schema file. */
    public static String resourceOf(String area) {
        return BASE + area + ".sql";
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

    private static void apply(String area, String sql) {
        try (TransactionLegacy txn = TransactionLegacy.open(TransactionLegacy.CLOUD_DB)) {
            Connection conn = txn.getConnection();
            int n = 0;
            for (String stmt : statements(sql)) {
                try (Statement s = conn.createStatement()) {
                    s.execute(stmt);
                    n++;
                }
            }
            LOG.debug("Voice schema {}: {} statements applied", area, n);
        } catch (Exception e) {
            throw new CloudRuntimeException("Cannot apply the Voice " + area + " schema: " + e.getMessage(), e);
        }
    }

    /** Adds a column to a {@code cloud} table when {@code information_schema} does not list it (MySQL has no ADD COLUMN IF NOT EXISTS). */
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
