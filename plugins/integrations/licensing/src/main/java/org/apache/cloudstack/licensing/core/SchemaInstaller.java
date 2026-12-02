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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Applies the plugin-owned, idempotent {@code CREATE TABLE IF NOT EXISTS cloud.spla_*} files (DESIGN 2.2). Core lists all five areas and ships the
 * four lane files empty; each lane fills its own file. Nothing goes into the CloudStack upgrade SQL.
 */
public final class SchemaInstaller {
    private static final Logger LOG = LogManager.getLogger(SchemaInstaller.class);
    private static final String BASE = "/org/apache/cloudstack/licensing/schema/spla-";
    /** Fixed order; core first. */
    public static final String[] AREAS = {"core", "windows", "directory", "report", "billing"};

    private SchemaInstaller() {
    }

    /** Applies every schema file present on the classpath. */
    public static void installAll() {
        for (String area : AREAS) {
            String sql = readResource(resourceOf(area));
            if (sql == null) {
                if ("core".equals(area)) {
                    throw new CloudRuntimeException("Missing Licensing core schema resource");
                }
                continue;
            }
            apply(area, sql);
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
            LOG.debug("Licensing schema {}: {} statements applied", area, n);
        } catch (Exception e) {
            throw new CloudRuntimeException("Cannot apply the Licensing " + area + " schema: " + e.getMessage(), e);
        }
    }
}
