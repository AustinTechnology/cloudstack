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
package org.apache.cloudstack.recoverylabs.evidence;

import java.time.Clock;
import java.time.Instant;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.RlModel.Job;
import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.engine.RetentionPolicy;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.EvidenceRow;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Result;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The daily purge (DESIGN 7.4). A run's artefacts expire when {@link RetentionPolicy#expiry} says so; the rule is core's so reports and evidence agree.
 * A report never pins artefacts, so nothing here looks at reports. Purging removes the objects and keeps each row with its hash.
 */
public class RetentionPurger {
    private static final Logger LOG = LogManager.getLogger(RetentionPurger.class);

    @Inject
    private EvidenceRepo repo;
    @Inject
    private RlStore store;
    @Inject
    private EvidenceStoreImpl evidenceStore;
    @Inject
    private EvidenceSettings settings;
    @Inject
    private HistoryService history;
    private Clock clock = Clock.systemUTC();

    public RetentionPurger() {
    }

    public RetentionPurger(EvidenceRepo repo, RlStore store, EvidenceStoreImpl evidenceStore, EvidenceSettings settings, HistoryService history, Clock clock) {
        this.repo = repo;
        this.store = store;
        this.evidenceStore = evidenceStore;
        this.settings = settings;
        this.history = history;
        this.clock = clock;
    }

    /** @return the number of artefacts purged. One failing object does not stop the others. */
    public int purgeExpired() {
        Instant now = clock.instant();
        int purged = 0;
        for (long runId : repo.runsWithLiveEvidence()) {
            Run run = store.findRun(runId);
            if (run == null || run.ended == null || run.result == null) {
                continue;
            }
            Result result = Result.parse(run.result);
            if (result == null) {
                continue;
            }
            Job job = store.findJob(run.jobId);
            Integer override = job == null ? null : job.retentionDays;
            Instant expiry = RetentionPolicy.expiry(run.ended, result, settings.runDays(run.domainId), settings.failedDays(run.domainId), override);
            if (now.isBefore(expiry)) {
                continue;
            }
            int n = 0;
            for (EvidenceRow row : repo.liveEvidenceOfRun(runId)) {
                try {
                    evidenceStore.purge(row);
                    n++;
                } catch (RuntimeException e) {
                    LOG.warn("Evidence purge of {} failed: {}", row.objectKey, e.getMessage());
                }
            }
            if (n > 0) {
                purged += n;
                history.record("run", run.uuid, "PURGED", n + " evidence artefacts purged at the end of retention (expired " + expiry + "); their hashes are kept", null);
            }
        }
        return purged;
    }
}
