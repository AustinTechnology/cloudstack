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
package org.apache.cloudstack.recoverylabs.reports;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZonedDateTime;

/** Calendar months in AWST (DESIGN 3.7). A period is {@code YYYY-MM}. */
public final class Periods {
    /** The monthly report is written on the 1st at 09:00 AWST. */
    public static final LocalTime DUE_TIME = LocalTime.of(9, 0);
    /** A management server that was down at 09:00 on the 1st still writes the report for this many days. */
    public static final int CATCH_UP_DAYS = 3;

    private Periods() {
    }

    public static String of(Instant t) {
        return YearMonth.from(t.atZone(ReportRenderer.AWST)).toString();
    }

    public static YearMonth parse(String period) {
        if (period == null || !period.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            throw new IllegalArgumentException("period must be a calendar month written YYYY-MM");
        }
        return YearMonth.parse(period);
    }

    public static Instant start(String period) {
        return parse(period).atDay(1).atStartOfDay(ReportRenderer.AWST).toInstant();
    }

    /** The first instant after the month. */
    public static Instant end(String period) {
        return parse(period).plusMonths(1).atDay(1).atStartOfDay(ReportRenderer.AWST).toInstant();
    }

    /** The month to report on now, or null when it is not the 1st 09:00 AWST (or within the catch-up days after it). */
    public static String due(Instant now) {
        ZonedDateTime z = now.atZone(ReportRenderer.AWST);
        LocalDate first = z.toLocalDate().withDayOfMonth(1);
        Instant opens = first.atTime(DUE_TIME).atZone(ReportRenderer.AWST).toInstant();
        if (now.isBefore(opens) || !now.isBefore(opens.plus(java.time.Duration.ofDays(CATCH_UP_DAYS)))) {
            return null;
        }
        return YearMonth.from(first).minusMonths(1).toString();
    }

    /** The reporting month before this one, for an on-demand report with no period. */
    public static String previous(Instant now) {
        return YearMonth.from(now.atZone(ReportRenderer.AWST)).minusMonths(1).toString();
    }
}
