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
package org.apache.cloudstack.voice.cdr;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Time rules of the CDR lane (DESIGN 6.2 item 4, 6.7). OTW's {@code Date Time} is AEST, a fixed UTC+10 with no daylight saving (live-confirmed with a
 * timed test call): it is stored as UTC, and the display day is the AWST date. A billing period is whatever HaloPSA says; the helpers here only
 * name the GMT calendar month that HaloPSA uses today, for the pieces that need a period before HaloPSA has asked (the allowance pool and the
 * international alert).
 */
public final class CdrTime {
    public static final ZoneId PERTH = ZoneId.of("Australia/Perth");
    public static final ZoneId DEFAULT_CARRIER_ZONE = ZoneId.of("Australia/Brisbane");
    private static final DateTimeFormatter CARRIER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private CdrTime() {
    }

    /** {@code 2026-11-30 02:39:27} (AEST) to {@code 2026-11-29T16:39:27Z}. */
    public static Instant startUtc(String carrierTime, ZoneId carrierZone) {
        return LocalDateTime.parse(carrierTime.trim(), CARRIER).atZone(carrierZone).toInstant();
    }

    /** The AWST calendar day, for display buckets only. */
    public static LocalDate usageDay(Instant utc) {
        return utc.atZone(PERTH).toLocalDate();
    }

    /** The calendar date in the carrier's zone: the unit of OTW's date export. */
    public static LocalDate carrierDate(Instant utc, ZoneId carrierZone) {
        return utc.atZone(carrierZone).toLocalDate();
    }

    public static Instant dayStart(LocalDate carrierDate, ZoneId carrierZone) {
        return carrierDate.atStartOfDay(carrierZone).toInstant();
    }

    public static Instant dayEnd(LocalDate carrierDate, ZoneId carrierZone) {
        return carrierDate.plusDays(1).atStartOfDay(carrierZone).toInstant();
    }

    /** {@code halo:2026-12}: the key HaloPSA uses for the GMT month containing the instant. */
    public static String monthKey(Instant utc) {
        LocalDate d = utc.atZone(ZoneOffset.UTC).toLocalDate();
        return String.format("halo:%04d-%02d", d.getYear(), d.getMonthValue());
    }

    public static Instant monthStart(Instant utc) {
        return utc.atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    public static Instant monthEnd(Instant utc) {
        return utc.atZone(ZoneOffset.UTC).toLocalDate().withDayOfMonth(1).plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    /** {@code H:MM:SS}; hours can exceed 24. */
    public static String hms(long seconds) {
        return String.format("%d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60);
    }
}
