// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Resolves CloudStack resource UUIDs to their display names, for rendering only; the UUIDs stay the identity in every API. */
final class NameResolver {
    // Only these fixed table/column pairs are queried; the UUID list is always bound as parameters.
    private static final String[][] SOURCES = {
        {"host", "name"}, {"cluster", "name"}, {"storage_pool", "name"}, {"disk_offering", "name"}, {"service_offering", "name"},
        {"networks", "name"}, {"account", "account_name"}, {"vm_template", "name"}, {"user_vm", null}, {"data_center", "name"}};

    private NameResolver() { }

    static boolean isUuid(Object value) {
        if (!(value instanceof String)) { return false; }
        try { return UUID.fromString((String) value).toString().equals(value); } catch (IllegalArgumentException e) { return false; }
    }

    /** UUID to name for every UUID found; unknown UUIDs are simply absent. */
    static Map<String, String> resolve(Connection c, Collection<String> uuids) throws SQLException {
        Set<String> wanted = new LinkedHashSet<>();
        for (String u : uuids) { if (isUuid(u)) { wanted.add(u); } }
        Map<String, String> out = new HashMap<>();
        if (wanted.isEmpty()) { return out; }
        String marks = String.join(",", java.util.Collections.nCopies(wanted.size(), "?"));
        for (String[] s : SOURCES) {
            Set<String> left = new LinkedHashSet<>(wanted); left.removeAll(out.keySet());
            if (left.isEmpty()) { break; }
            String sql = "user_vm".equals(s[0])
                    ? "SELECT i.uuid,u.display_name FROM vm_instance i JOIN user_vm u ON u.id=i.id WHERE i.uuid IN (" + marks + ")"
                    : "SELECT uuid," + s[1] + " FROM " + s[0] + " WHERE uuid IN (" + marks + ")";
            try (PreparedStatement p = c.prepareStatement(sql)) {
                int i = 1; for (String u : wanted) { p.setString(i++, u); }
                try (ResultSet r = p.executeQuery()) { while (r.next()) { if (r.getString(2) != null) { out.putIfAbsent(r.getString(1), r.getString(2)); } } }
            } catch (SQLException e) { /* a table without uuid or name in this schema: names are best effort */ }
        }
        return out;
    }
}
