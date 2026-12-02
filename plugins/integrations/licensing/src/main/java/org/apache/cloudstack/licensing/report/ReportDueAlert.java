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
package org.apache.cloudstack.licensing.report;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.core.LicensingAlerts;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.engine.UsageManager;
import org.apache.cloudstack.licensing.report.ReportStore.ReportRow;

/**
 * "Report not final" (DESIGN 8.2, 10), a subject of alert 126 raised through {@link LicensingAlerts#raiseOnSet}. The members are every ended period with
 * counted days whose report is not final: "overdue" once the due day (AWST) of the following month has come, and "last day" on that month's last day. So the
 * alert fires once at the due day and once more on the last day, stays quiet while the set only changes by the last-day member dropping out, and says
 * "Recovered" when the last such report is finalised. raiseOnSet records the first call without alerting, so after a restart the members already
 * alerted (kept in History) are primed first and are not alerted again.
 */
public class ReportDueAlert {
    static final String KEY = "licensing.report.not.final";
    static final String SUBJECT = "Licensing: SPLA report not final";
    static final String ALERTED = "SELECT 1 AS x FROM cloud.spla_history WHERE resource_type = 'report' AND resource_uuid = ? AND event_type = 'SPLA.REPORT.ALERT' AND description = ? LIMIT 1";
    private static final ZoneId PERTH = ZoneId.of("Australia/Perth");

    @Inject
    private LicensingAlerts alerts;
    @Inject
    private ReportStore store;
    @Inject
    private UsageManager usage;
    @Inject
    private HistoryService history;

    private final Set<String> primed = ConcurrentHashMap.newKeySet();

    /** Periods (halo:YYYY-MM) that ended before {@code todayGmt}, have their last day closed and no final report. */
    List<String> pendingPeriods(LocalDate todayGmt, Set<String> finals) {
        List<String> out = new ArrayList<>();
        YearMonth current = YearMonth.from(todayGmt);
        for (String ym : store.monthsWithData()) {
            YearMonth m = YearMonth.parse(ym);
            String key = "halo:" + ym;
            if (m.isBefore(current) && !finals.contains(key) && usage.dayClosed(m.atEndOfMonth())) {
                out.add(key);
            }
        }
        return out;
    }

    /** The alert members for a day in AWST given the pending periods. Pure. */
    static Set<String> members(LocalDate todayAwst, int dueDay, List<String> pending) {
        Set<String> out = new TreeSet<>();
        for (String period : pending) {
            YearMonth next = YearMonth.parse(period.substring("halo:".length())).plusMonths(1);
            LocalDate due = next.atDay(Math.min(Math.max(dueDay, 1), next.lengthOfMonth()));
            if (!todayAwst.isBefore(due)) {
                out.add(period + " overdue (due " + due + " AWST)");
            }
            if (todayAwst.equals(next.atEndOfMonth())) {
                out.add(period + " last day to finalise");
            }
        }
        return out;
    }

    public void run(Instant now) {
        Set<String> finals = new HashSet<>();
        for (ReportRow r : store.all()) {
            if (r.isFinal()) {
                finals.add(r.periodKey);
            }
        }
        Set<String> members = members(now.atZone(PERTH).toLocalDate(), ReportConfig.DueDay.value(), pendingPeriods(now.atZone(ZoneOffset.UTC).toLocalDate(), finals));
        if (primed.add(KEY)) {
            Set<String> already = new TreeSet<>();
            for (String m : members) {
                if (LicensingDb.queryOne(ALERTED, periodOf(m), m) != null) {
                    already.add(m);
                }
            }
            alerts.raiseOnSet(KEY, already, SUBJECT, added -> "");
        }
        Set<String> before = new TreeSet<>(members);
        boolean sent = alerts.raiseOnSet(KEY, members, SUBJECT,
                added -> added.size() + " SPLA report(s) are not final: " + LicensingAlerts.named(added) + ". Generate, review and finalise them in Licensing > Reports.");
        if (sent && !before.isEmpty()) {
            for (String m : before) {
                if (LicensingDb.queryOne(ALERTED, periodOf(m), m) == null) {
                    history.record("report", periodOf(m), "SPLA.REPORT.ALERT", m, null);
                }
            }
        }
    }

    private static String periodOf(String member) {
        return member.substring(0, member.indexOf(' '));
    }
}
