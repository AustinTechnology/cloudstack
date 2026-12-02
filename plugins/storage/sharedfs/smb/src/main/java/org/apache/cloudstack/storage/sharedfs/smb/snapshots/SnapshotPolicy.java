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

import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.apache.commons.lang3.StringUtils;

/**
 * The snapshot policy of one file server (DESIGN 8.1): when scheduled snapshots are taken and how many are kept. An immutable value;
 * {@link #defaults()} is what a server without a stored row uses.
 */
public final class SnapshotPolicy {
    public static final String OFF = "off";
    public static final String HOURLY = "hourly";
    public static final String DAILY = "daily";
    public static final String DEFAULT_ZONE = "Australia/Perth";

    public final String schedule;
    public final List<Integer> hours;
    public final Set<DayOfWeek> days;
    public final String timezone;
    public final int keepHourly;
    public final int keepDaily;
    public final int keepWeekly;
    /** False for the default policy of a server that has no stored row. */
    public final boolean stored;

    public SnapshotPolicy(String schedule, List<Integer> hours, Set<DayOfWeek> days, String timezone, int keepHourly, int keepDaily, int keepWeekly, boolean stored) {
        this.schedule = schedule;
        this.hours = Collections.unmodifiableList(new ArrayList<>(new TreeSet<>(hours)));
        this.days = Collections.unmodifiableSet(days.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(days));
        this.timezone = timezone;
        this.keepHourly = keepHourly;
        this.keepDaily = keepDaily;
        this.keepWeekly = keepWeekly;
        this.stored = stored;
    }

    /** Weekdays at 07:00, 12:00 and 17:00 AWST, keeping the last 15 of them (one working week) plus 4 weekly copies. */
    public static SnapshotPolicy defaults() {
        return new SnapshotPolicy(HOURLY, List.of(7, 12, 17), EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), DEFAULT_ZONE, 15, 0, 4, false);
    }

    public boolean isOff() {
        return OFF.equals(schedule);
    }

    public ZoneId zone() {
        return ZoneId.of(timezone);
    }

    public int totalKept() {
        return keepHourly + keepDaily + keepWeekly;
    }

    public String hoursCsv() {
        List<String> s = new ArrayList<>();
        for (Integer h : hours) {
            s.add(h.toString());
        }
        return String.join(",", s);
    }

    public String daysCsv() {
        List<String> s = new ArrayList<>();
        for (DayOfWeek d : days) {
            s.add(d.name().substring(0, 3));
        }
        return String.join(",", s);
    }

    /** Parses "7,12,17"; throws IllegalArgumentException with a message fit for the customer. */
    public static List<Integer> parseHours(String csv) {
        List<Integer> out = new ArrayList<>();
        for (String p : StringUtils.split(StringUtils.defaultString(csv), ',')) {
            try {
                int h = Integer.parseInt(p.trim());
                if (h < 0 || h > 23) {
                    throw new NumberFormatException();
                }
                if (!out.contains(h)) {
                    out.add(h);
                }
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Hours must be whole numbers from 0 to 23, comma separated: " + csv);
            }
        }
        return out;
    }

    /** Parses "MON,TUE" (three letter or full English names, any case). */
    public static Set<DayOfWeek> parseDays(String csv) {
        Set<DayOfWeek> out = EnumSet.noneOf(DayOfWeek.class);
        for (String p : StringUtils.split(StringUtils.defaultString(csv), ',')) {
            String t = p.trim().toUpperCase();
            boolean found = false;
            for (DayOfWeek d : DayOfWeek.values()) {
                if (t.length() >= 3 && d.name().startsWith(t)) {
                    out.add(d);
                    found = true;
                    break;
                }
            }
            if (!found) {
                throw new IllegalArgumentException("Days must be names such as MON,TUE,WED: " + csv);
            }
        }
        return out;
    }

    /**
     * Builds a policy from an update request: a null argument keeps the value of {@code current}. Refuses what cannot work.
     * {@code maxKeep} is {@code fileshares.snapshot.max.keep} of the server's domain (and never above 64, the VSS limit per volume).
     */
    public static SnapshotPolicy merge(SnapshotPolicy current, String schedule, String hoursCsv, String daysCsv, String timezone, Integer keepHourly, Integer keepDaily,
            Integer keepWeekly, int maxKeep) {
        String sch = schedule == null ? current.schedule : schedule.toLowerCase();
        if (!OFF.equals(sch) && !HOURLY.equals(sch) && !DAILY.equals(sch)) {
            throw new IllegalArgumentException("schedule must be off, hourly or daily");
        }
        List<Integer> hrs = hoursCsv == null ? current.hours : parseHours(hoursCsv);
        if (hoursCsv == null && schedule != null && !sch.equals(current.schedule)) {
            hrs = DAILY.equals(sch) && hrs.size() != 1 ? List.of(2) : hrs;
        }
        Set<DayOfWeek> dys = daysCsv == null ? current.days : parseDays(daysCsv);
        String tz = timezone == null ? current.timezone : timezone;
        try {
            ZoneId.of(tz);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Unknown time zone " + tz);
        }
        int kh = keepHourly == null ? current.keepHourly : keepHourly;
        int kd = keepDaily == null ? current.keepDaily : keepDaily;
        int kw = keepWeekly == null ? current.keepWeekly : keepWeekly;
        if (kh < 0 || kd < 0 || kw < 0) {
            throw new IllegalArgumentException("Retention counts cannot be negative");
        }
        if (!OFF.equals(sch)) {
            if (hrs.isEmpty()) {
                throw new IllegalArgumentException("Give at least one hour");
            }
            if (DAILY.equals(sch) && hrs.size() != 1) {
                throw new IllegalArgumentException("A daily schedule takes exactly one hour");
            }
            if (dys.isEmpty()) {
                throw new IllegalArgumentException("Give at least one day");
            }
            if (kh + kd + kw < 1) {
                throw new IllegalArgumentException("Keep at least one snapshot, or switch the schedule off");
            }
        }
        int cap = Math.min(maxKeep, 64);
        if (kh + kd + kw > cap) {
            throw new IllegalArgumentException("At most " + cap + " scheduled snapshots can be kept (keephourly + keepdaily + keepweekly), the limit is fileshares.snapshot.max.keep");
        }
        return new SnapshotPolicy(sch, hrs, dys, tz, kh, kd, kw, true);
    }
}
