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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The time arithmetic of the snapshot schedule. Pure, so it is tested with fixed clocks. */
public final class SnapshotSchedule {
    private static final DateTimeFormatter TOKEN = DateTimeFormatter.ofPattern("yyyy.MM.dd-HH.mm.ss").withZone(ZoneId.of("UTC"));
    private static final String TOKEN_PREFIX = "@GMT-";
    /** Longest look-back or look-ahead when no allowed day is found: a policy with at least one day always has a slot within a week. */
    private static final int SEARCH_DAYS = 8;

    private SnapshotSchedule() {
    }

    /** The newest scheduled time at or before {@code now}, or null when the policy is off or has no slot. */
    public static Instant latestSlot(SnapshotPolicy p, Instant now) {
        if (p.isOff() || p.hours.isEmpty() || p.days.isEmpty()) {
            return null;
        }
        ZoneId zone = p.zone();
        LocalDate today = now.atZone(zone).toLocalDate();
        List<Integer> descending = new ArrayList<>(p.hours);
        Collections.reverse(descending);
        for (int back = 0; back < SEARCH_DAYS; back++) {
            LocalDate day = today.minusDays(back);
            if (!p.days.contains(day.getDayOfWeek())) {
                continue;
            }
            for (int h : descending) {
                Instant candidate = day.atTime(h, 0).atZone(zone).toInstant();
                if (!candidate.isAfter(now)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /** The first scheduled time after {@code now}, or null when the policy is off or has no slot. */
    public static Instant nextSlot(SnapshotPolicy p, Instant now) {
        if (p.isOff() || p.hours.isEmpty() || p.days.isEmpty()) {
            return null;
        }
        ZoneId zone = p.zone();
        LocalDate today = now.atZone(zone).toLocalDate();
        for (int ahead = 0; ahead < SEARCH_DAYS; ahead++) {
            LocalDate day = today.plusDays(ahead);
            if (!p.days.contains(day.getDayOfWeek())) {
                continue;
            }
            for (int h : p.hours) {
                Instant candidate = day.atTime(h, 0).atZone(zone).toInstant();
                if (candidate.isAfter(now)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /**
     * True when a scheduled snapshot is due: there is a slot at or before {@code now} that is after the server was created and after the last
     * scheduled attempt (successful or not). One attempt per slot: a failed one is not retried until the next slot.
     */
    public static boolean due(SnapshotPolicy p, Instant now, Instant lastAttempt, Instant serverCreated) {
        Instant slot = latestSlot(p, now);
        if (slot == null) {
            return false;
        }
        if (serverCreated != null && !slot.isAfter(serverCreated)) {
            return false;
        }
        return lastAttempt == null || lastAttempt.isBefore(slot);
    }

    /** {@code @GMT-YYYY.MM.DD-HH.MM.SS} in UTC, the token Samba's shadow_copy2 and Windows Previous Versions understand. */
    public static String token(Instant t) {
        return TOKEN_PREFIX + TOKEN.format(t);
    }

    /** The instant a token names; null when {@code token} is not a GMT token. */
    public static Instant parseToken(String token) {
        if (token == null || !token.startsWith(TOKEN_PREFIX)) {
            return null;
        }
        try {
            return ZonedDateTime.parse(token.substring(TOKEN_PREFIX.length()), TOKEN).toInstant();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The week of an instant in the policy zone, as a sortable key (ISO week-based year and week, Monday first). */
    public static long weekKey(Instant t, ZoneId zone) {
        ZonedDateTime z = t.atZone(zone);
        return z.get(IsoFields.WEEK_BASED_YEAR) * 100L + z.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    public static long dayKey(Instant t, ZoneId zone) {
        return t.atZone(zone).toLocalDate().toEpochDay();
    }

    /** How long until {@code to}; never negative. */
    public static Duration until(Instant now, Instant to) {
        return to.isBefore(now) ? Duration.ZERO : Duration.between(now, to);
    }
}
