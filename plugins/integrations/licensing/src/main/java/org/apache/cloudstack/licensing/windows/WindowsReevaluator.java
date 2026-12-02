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
package org.apache.cloudstack.licensing.windows;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.licensing.assign.FrozenGuard;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.engine.DayEvaluator;
import org.apache.cloudstack.licensing.spi.OsClassification;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.db.GlobalLock;

/**
 * Makes a dated change effective for days already sampled. The sampler stores the OS class of each VM per day and the evaluator reads that row, so a class
 * override with an earlier start day must rewrite those rows, and a host profile with an earlier start day needs the days evaluated again. Runs under the
 * sampler's GlobalLock so it never interleaves with a tick. At most the latest {@link #MAX_DAYS} days are evaluated in one call; older days keep their
 * numbers until {@code refreshSplaUsage day=} (the response says how many were left).
 */
public class WindowsReevaluator {
    private static final Logger LOG = LogManager.getLogger(WindowsReevaluator.class);
    static final int MAX_DAYS = 62;
    static final int LOCK_WAIT_SECONDS = 20;

    static final String VM_DAYS = "SELECT d.day AS day, g.display_name AS os_name, gc.name AS os_category FROM cloud.spla_vm_day d "
            + "LEFT JOIN cloud.guest_os g ON g.id = d.guest_os_id LEFT JOIN cloud.guest_os_category gc ON gc.id = g.category_id "
            + "WHERE d.vm_id = ? AND d.day >= ? AND d.day <= ? ORDER BY d.day";
    static final String HALO_DETAIL = "SELECT value FROM cloud.vm_instance_details WHERE vm_id = ? AND name = 'halo.billing.spla'";
    static final String SET_CLASS = "UPDATE cloud.spla_vm_day SET os_class = ?, os_source = ?, exempt_reason = ? WHERE vm_id = ? AND day = ?";
    static final String EVALUATED_DAYS = "SELECT day FROM cloud.spla_day WHERE day >= ? AND day <= ? ORDER BY day";

    /** What a call did. */
    public static final class Result {
        public final int reclassified;
        public final int evaluated;
        public final int skipped;

        Result(int reclassified, int evaluated, int skipped) {
            this.reclassified = reclassified;
            this.evaluated = evaluated;
            this.skipped = skipped;
        }
    }

    @Inject
    private DayEvaluator evaluator;
    @Inject
    private VmClassStore classes;
    @Inject
    private FrozenGuard guard;

    /** Runs the body under the sampler's lock; refuses (before anything is written) when the sampler of another server holds it too long. */
    public <T> T locked(Supplier<T> body) {
        GlobalLock lock = GlobalLock.getInternLock("licensing.sampler");
        try {
            if (!lock.lock(LOCK_WAIT_SECONDS)) {
                throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "The Licensing sampler is busy; try again in a minute");
            }
            try {
                return body.get();
            } finally {
                lock.unlock();
            }
        } finally {
            lock.releaseRef();
        }
    }

    /** Rewrites the OS class of the VM's stored days from {@code from} to today through the ladder, then evaluates those days again. Call under {@link #locked}. */
    public Result reclassify(long vmId, LocalDate from) {
        LocalDate today = guard.today();
        if (from.isAfter(today)) {
            return new Result(0, 0, 0);
        }
        List<OsOverride> overrides = classes.forVm(vmId);
        Row halo = LicensingDb.queryOne(HALO_DETAIL, vmId);
        String haloSpla = halo == null ? null : halo.str("value");
        List<LocalDate> days = new ArrayList<>();
        for (Row r : LicensingDb.query(VM_DAYS, vmId, from, today)) {
            LocalDate day = r.date("day");
            String cls = null;
            for (OsOverride o : overrides) {
                if (o.covers(day)) {
                    cls = o.osClass;
                }
            }
            OsClassification oc = WindowsOsClassProvider.ladder(cls, haloSpla, r.str("os_name"), r.str("os_category"));
            LicensingDb.update(SET_CLASS, oc.osClass(), oc.source(), oc.exemptReason(), vmId, day);
            days.add(day);
        }
        int[] done = evaluate(days);
        return new Result(days.size(), done[0], done[1]);
    }

    /** Evaluates every stored day from {@code from} to today again (a host profile changed). Call under {@link #locked}. */
    public Result reevaluateFrom(LocalDate from) {
        LocalDate today = guard.today();
        List<LocalDate> days = new ArrayList<>();
        if (!from.isAfter(today)) {
            for (Row r : LicensingDb.query(EVALUATED_DAYS, from, today)) {
                days.add(r.date("day"));
            }
        }
        int[] done = evaluate(days);
        return new Result(0, done[0], done[1]);
    }

    /** Returns {evaluated, skipped}. The most recent {@link #MAX_DAYS} days are evaluated; a failing day is logged and counted as skipped. */
    private int[] evaluate(List<LocalDate> days) {
        LocalDate today = guard.today();
        int skip = Math.max(0, days.size() - MAX_DAYS);
        int evaluated = 0;
        int skipped = skip;
        for (int i = skip; i < days.size(); i++) {
            LocalDate d = days.get(i);
            try {
                if (evaluator.evaluate(d, d.isBefore(today)) == null) {
                    skipped++;
                } else {
                    evaluated++;
                }
            } catch (RuntimeException e) {
                LOG.warn("Licensing could not evaluate {} again: {}", d, e.getMessage());
                skipped++;
            }
        }
        return new int[] {evaluated, skipped};
    }
}
