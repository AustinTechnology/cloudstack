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
package org.apache.cloudstack.recoverylabs.schedule;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.springframework.scheduling.support.CronExpression;

/**
 * Cron rules of the scheduler (DESIGN 3.5). A schedule is five fields; Spring's {@link CronExpression} wants six, so a leading seconds field of 0 is
 * added. Macros such as {@code @daily} are refused: the stored text is what an admin reads back.
 */
public final class CronRules {
    /** How many fires are looked at when checking the spacing. */
    public static final int LOOKAHEAD = 200;

    private CronRules() {
    }

    /** The parsed expression, or an {@link IllegalArgumentException} whose message tells the admin what is wrong. */
    public static CronExpression parse(String cron) {
        if (cron == null || cron.trim().isEmpty()) {
            throw new IllegalArgumentException("cron is required: five fields (minute hour day-of-month month day-of-week), for example 0 2 * * *");
        }
        String[] f = cron.trim().split("\\s+");
        if (f.length != 5) {
            throw new IllegalArgumentException("cron must have five fields (minute hour day-of-month month day-of-week), for example 0 2 * * *; got " + f.length);
        }
        try {
            return CronExpression.parse("0 " + String.join(" ", f));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("cron is not valid: " + e.getMessage());
        }
    }

    /** The cron with its fields separated by single spaces, as it is stored. */
    public static String normalise(String cron) {
        return String.join(" ", cron.trim().split("\\s+"));
    }

    /** The first fire strictly after {@code after}, or null when the expression never fires again. */
    public static Instant next(String cron, ZoneId zone, Instant after) {
        return next(parse(cron), zone, after);
    }

    public static Instant next(CronExpression expr, ZoneId zone, Instant after) {
        ZonedDateTime n = expr.next(after.atZone(zone));
        return n == null ? null : n.toInstant();
    }

    /**
     * Validates a cron for a schedule and returns its first fire. Rejects an expression with fewer than two fires, and one where any two of its next
     * {@link #LOOKAHEAD} fires are closer than {@code minIntervalMinutes} (consecutive fires are the closest pairs, so only those are compared).
     */
    public static Instant check(String cron, ZoneId zone, int minIntervalMinutes, Instant from) {
        CronExpression expr = parse(cron);
        Instant first = next(expr, zone, from);
        if (first == null) {
            throw new IllegalArgumentException("cron never fires");
        }
        Instant prev = first;
        int fires = 1;
        Duration min = Duration.ofMinutes(minIntervalMinutes);
        while (fires < LOOKAHEAD) {
            Instant n = next(expr, zone, prev);
            if (n == null) {
                break;
            }
            if (Duration.between(prev, n).compareTo(min) < 0) {
                throw new IllegalArgumentException("Two runs of this schedule would start " + Duration.between(prev, n).toMinutes()
                        + " minutes apart (" + prev.atZone(zone).toLocalDateTime() + " and " + n.atZone(zone).toLocalDateTime()
                        + "); the minimum is " + minIntervalMinutes + " minutes (recoverylabs.schedule.min.interval.minutes)");
            }
            prev = n;
            fires++;
        }
        if (fires < 2) {
            throw new IllegalArgumentException("cron fires only once; a schedule needs a repeating cron");
        }
        return first;
    }
}
