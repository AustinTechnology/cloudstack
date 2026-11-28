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
package org.apache.cloudstack.halopsa.core.client;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

import com.fasterxml.jackson.databind.JsonNode;

/** Halo conventions: offsetless UTC dates, {@code 1899-12-30T00:00:00} = unset, {@code 0} / {@code -1} = "no object". */
public final class HaloJson {
    public static final String UNSET_DATE_PREFIX = "1899-12-30";

    private HaloJson() {
    }

    /** Parses a Halo date as UTC; returns {@code null} for the unset sentinel, null, or blank. */
    public static Instant parseDate(String s) {
        if (s == null || s.trim().isEmpty() || s.startsWith(UNSET_DATE_PREFIX)) {
            return null;
        }
        String t = s.trim();
        try {
            if (t.endsWith("Z") || t.matches(".*[+-]\\d\\d:\\d\\d$")) {
                return java.time.OffsetDateTime.parse(t).toInstant();
            }
            return LocalDateTime.parse(t).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** True for the id sentinels Halo uses for "none". */
    public static boolean isNone(long id) {
        return id <= 0;
    }

    /** The id as a Long, or {@code null} for missing, null or sentinel values. */
    public static Long idOrNull(JsonNode n, String field) {
        if (n == null || !n.hasNonNull(field)) {
            return null;
        }
        long v = n.get(field).asLong();
        return isNone(v) ? null : v;
    }

    public static String text(JsonNode n, String field) {
        return n == null || !n.hasNonNull(field) ? null : n.get(field).asText();
    }
}
