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

import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.voice.carrier.CarrierCdr;
import org.apache.cloudstack.voice.carrier.CdrRow;
import org.apache.cloudstack.voice.carrier.otw.OtwCdr;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceServices;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The hourly {@code cdr} stream (DESIGN 3.2, 6.2): the union of OTW's date export (carrier dates today-2 to today, or from the last covered date when
 * earlier runs failed, at most 31 days per request and 55 days back) and the uninvoiced CSV, upserted on {@code (Call ID, Date Time)}. Each successful
 * fetch records which carrier dates it covered and when it started: period readiness (6.7) depends on that, not on the rows themselves. Then unattributed
 * calls are retried, new and changed calls are rated, and the usage totals of the touched days are rebuilt.
 */
public class CdrIngest {
    private static final Logger LOG = LogManager.getLogger(CdrIngest.class);
    /** The contract allows a start up to 58 days back; plan on 55. */
    static final int MAX_HISTORY = 55;
    /** Carrier "date" recorded for the uninvoiced snapshot, which has no date. */
    static final LocalDate UNINVOICED_DATE = LocalDate.of(1970, 1, 1);

    @Inject
    private CdrImporter importer;
    @Inject
    private CdrRating rating;
    @Inject
    private AssignmentService assignments;
    @Inject
    private VoiceServices services;

    /** First carrier date to export: today-2, or the last covered date when the stream was down, never earlier than {@code today - 55}. */
    static LocalDate exportFrom(LocalDate today, LocalDate lastCovered) {
        LocalDate from = today.minusDays(2);
        if (lastCovered != null && lastCovered.isBefore(from)) {
            from = lastCovered;
        }
        LocalDate floor = today.minusDays(MAX_HISTORY);
        return from.isBefore(floor) ? floor : from;
    }

    /** Date ranges of at most 31 days (a difference of 31), oldest first. */
    static List<LocalDate[]> chunks(LocalDate from, LocalDate to) {
        List<LocalDate[]> out = new ArrayList<>();
        for (LocalDate s = from; !s.isAfter(to); ) {
            LocalDate e = s.plusDays(OtwCdr.MAX_RANGE_DAYS).isAfter(to) ? to : s.plusDays(OtwCdr.MAX_RANGE_DAYS);
            out.add(new LocalDate[] {s, e});
            s = e.plusDays(1);
        }
        return out;
    }

    /** One pass for a provider. Returns a one-line summary. The first failure is rethrown after the other source and the rating pass have run. */
    public String run(long providerId, CarrierCdr cdr) {
        ZoneId z = CdrConfig.carrierZone();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        DbCdrLookups lookups = new DbCdrLookups(assignments, services, providerId);
        Set<LocalDate> days = new HashSet<>();
        StringBuilder summary = new StringBuilder();
        RuntimeException failure = null;

        try {
            LocalDate today = CdrTime.carrierDate(now, z);
            VoiceDb.Row last = VoiceDb.queryOne("SELECT MAX(carrier_date) AS d FROM cloud.voice_cdr_coverage WHERE provider_id = ? AND kind = 'export'", providerId);
            LocalDate lastCovered = last == null || last.get("d") == null ? null : LocalDate.parse(last.str("d").substring(0, 10));
            LocalDate from = exportFrom(today, lastCovered);
            if (lastCovered != null && lastCovered.isBefore(today.minusDays(MAX_HISTORY))) {
                LOG.warn("Voice CDR: the export has not run since {}; OTW only goes back {} days, the rest comes from the invoice", lastCovered, MAX_HISTORY);
            }
            for (LocalDate[] c : chunks(from, today)) {
                Instant started = Instant.now().truncatedTo(ChronoUnit.MILLIS);
                List<CdrRow> rows = cdr.export(c[0], c[1]);
                CdrImporter.Stats st = importer.importRows(providerId, rows, "export", z, lookups, now);
                days.addAll(st.usageDays);
                coverage(providerId, "export", c[0], c[1], started);
                summary.append("export ").append(c[0]).append("..").append(c[1]).append(": ").append(rows.size()).append(" rows, ").append(st).append("; ");
            }
        } catch (RuntimeException e) {
            failure = e;
            LOG.warn("Voice CDR: the date export failed: {}", e.getMessage());
        }

        try {
            Instant started = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            List<CdrRow> rows = cdr.uninvoiced();
            CdrImporter.Stats st = importer.importRows(providerId, rows, "uninvoiced", z, lookups, now);
            days.addAll(st.usageDays);
            coverage(providerId, "uninvoiced", UNINVOICED_DATE, UNINVOICED_DATE, started);
            summary.append("uninvoiced: ").append(rows.size()).append(" rows, ").append(st).append("; ");
        } catch (RuntimeException e) {
            if (failure == null) {
                failure = e;
            }
            LOG.warn("Voice CDR: the uninvoiced download failed: {}", e.getMessage());
        }

        importer.reattribute(providerId, lookups);
        int rated = rating.ratePending(providerId, days, Instant.now().truncatedTo(ChronoUnit.MILLIS));
        rating.rebuildUsage(days, now);
        summary.append(rated).append(" rated");
        if (failure != null) {
            throw failure;
        }
        return summary.toString();
    }

    private static void coverage(long providerId, String kind, LocalDate from, LocalDate to, Instant started) {
        List<Object[]> rows = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            rows.add(new Object[] {providerId, kind, d, started});
        }
        VoiceDb.run(c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO cloud.voice_cdr_coverage (provider_id, kind, carrier_date, fetched_at) VALUES (?,?,?,?) "
                    + "ON DUPLICATE KEY UPDATE fetched_at = GREATEST(fetched_at, VALUES(fetched_at))")) {
                for (Object[] r : rows) {
                    CdrImporter.bind(ps, r);
                    ps.addBatch();
                }
                return ps.executeBatch();
            }
        });
    }
}
