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
package org.apache.cloudstack.halopsa.billing.engine;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * A billing service period. DESIGN P5: it is the GMT usage days 1..N of the month, which is 08:00 AWST on the 1st to 08:00 AWST on the 1st of the
 * next month. Dates in the engine are GMT usage days; AWST appears only in labels.
 */
public final class Period {
    public static final ZoneId AWST = ZoneId.of("Australia/Perth");
    private static final DateTimeFormatter LABEL = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", java.util.Locale.ENGLISH);

    private final YearMonth month;
    private final LocalDate through;

    private Period(YearMonth month, LocalDate through) {
        this.month = month;
        this.through = through;
    }

    private Period(YearMonth month) {
        this(month, null);
    }

    /**
     * A month cut off at a usage day, for previews of an unfinished month only (the quantity of the last day, the average over the days so far). A real run is
     * never built on it: the manager refuses a period that has not closed.
     */
    public static Period toDate(String yyyyMm, LocalDate through) {
        Period full = of(yyyyMm);
        if (through.isBefore(full.firstDay()) || through.isAfter(full.lastDay())) {
            throw new IllegalArgumentException("through must be inside " + yyyyMm);
        }
        return new Period(full.month, through);
    }

    public static Period of(String yyyyMm) {
        try {
            return new Period(YearMonth.parse(yyyyMm));
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("period must be yyyy-MM, got '" + yyyyMm + "'");
        }
    }

    public static Period of(YearMonth m) {
        return new Period(m);
    }

    public String id() {
        return month.toString();
    }

    public LocalDate firstDay() {
        return month.atDay(1);
    }

    public LocalDate lastDay() {
        return through != null ? through : month.atEndOfMonth();
    }

    public int days() {
        return lastDay().getDayOfMonth();
    }

    /** 00:00 GMT of the first usage day. */
    public Instant startUtc() {
        return firstDay().atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    /** 00:00 GMT of the day after the last usage day (exclusive end). */
    public Instant endUtc() {
        return lastDay().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    public String awstStartLabel() {
        return ZonedDateTime.ofInstant(startUtc(), AWST).format(LABEL) + " AWST";
    }

    public String awstEndLabel() {
        return ZonedDateTime.ofInstant(endUtc(), AWST).format(LABEL) + " AWST";
    }

    /** Header text for the preview: the service period as usage days plus its AWST span. */
    public String describe() {
        return (through != null ? "PARTIAL month, preview only: " : "") + "service period = GMT usage days " + firstDay() + " to " + lastDay() + " (" + awstStartLabel() + " to " + awstEndLabel() + ")";
    }

    public String monthLabel() {
        return month.format(DateTimeFormatter.ofPattern("MMM yyyy", java.util.Locale.ENGLISH));
    }

    /** The month whose usage is complete when the clock reads {@code now} (the previous calendar month in AWST). */
    public static Period previousMonth(Instant now) {
        return new Period(YearMonth.from(now.atZone(AWST)).minusMonths(1));
    }
}
