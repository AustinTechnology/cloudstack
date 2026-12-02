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
package org.apache.cloudstack.recoverylabs.engine;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.recoverylabs.core.RlModel.Run;
import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.cloudstack.recoverylabs.spi.OrphanScanner;
import org.apache.cloudstack.recoverylabs.spi.RlAlerts;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Phase;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.Result;
import org.apache.cloudstack.recoverylabs.spi.RlValues.OrphanRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Orphans and the sweeper (DESIGN 4.6, P15). An orphan is a leftover row of a finished run (its lab VLAN stays quarantined while any exists) or a
 * thing a lane's {@link OrphanScanner} finds on a target that no live run owns.
 *
 * <p>The sweeper starts alert-only. In {@code delete} mode it deletes only what carries every marker (pool, VMID range, tag and name prefix) and is
 * older than the grace period; a quarantined VLAN is never released by the sweeper, only by an admin through {@link #purge}.
 */
public class OrphanService {
    private static final Logger LOG = LogManager.getLogger(OrphanService.class);

    private final RlStore store;
    private final RlServices services;
    private final ResourceReaping reaping;
    private final EngineSettings settings;
    private final HistoryService history;
    private final RlAlerts alerts;
    private final Clock clock;

    public OrphanService(RlStore store, RlServices services, ResourceReaping reaping, EngineSettings settings, HistoryService history, RlAlerts alerts,
            Clock clock) {
        this.store = store;
        this.services = services;
        this.reaping = reaping;
        this.settings = settings;
        this.history = history;
        this.alerts = alerts;
        this.clock = clock;
    }

    public List<OrphanRef> list() {
        List<OrphanRef> out = new ArrayList<>();
        for (Run run : store.terminalRunsWithOpenResources()) {
            for (ResourceRow row : store.openResources(run.id)) {
                OrphanRef o = new OrphanRef();
                o.id = "res:" + row.id;
                o.kind = row.kind;
                o.extRef = row.extRef;
                o.target = "";
                o.runId = run.id;
                o.age = row.created;
                o.allMarkers = true;
                o.reason = ResourceKind.VLAN_LEASE.db().equals(row.kind)
                        ? "Lab VLAN quarantined: teardown of run " + run.uuid + " is incomplete" + (row.detail == null ? "" : " (" + row.detail + ")")
                        : "Left behind by run " + run.uuid + (row.detail == null ? "" : ": " + row.detail);
                out.add(o);
            }
        }
        Set<String> owned = new HashSet<>();
        for (Run run : store.activeRuns()) {
            for (ResourceRow row : store.openResources(run.id)) {
                owned.add(row.extRef);
            }
        }
        for (OrphanScanner s : services.scanners()) {
            try {
                for (OrphanRef o : s.scan(owned)) {
                    if (o.id == null) {
                        continue;
                    }
                    if (!o.id.startsWith("scan:")) {
                        o.id = "scan:" + o.id;
                    }
                    out.add(o);
                }
            } catch (RuntimeException e) {
                LOG.warn("Orphan scan failed: {}", e.getMessage());
            }
        }
        return out;
    }

    /**
     * Deletes one listed orphan after the admin confirmed it. For a quarantined lease this releases the VLAN, and only when nothing else of the run is
     * left; the run then leaves Input Required (rev 2, note 1: it is Failed from then on).
     * @return true when the orphan is verified gone
     */
    public boolean purge(String id, Long userId) {
        if (id != null && id.startsWith("res:")) {
            long rowId;
            try {
                rowId = Long.parseLong(id.substring(4));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Unknown orphan " + id);
            }
            ResourceRow row = store.resource(rowId);
            if (row == null || "deleted".equals(row.state)) {
                throw new IllegalArgumentException("Orphan " + id + " is not listed (it may have been cleared already)");
            }
            Run run = store.findRun(row.runId);
            if (run == null || !Phase.DONE.name().equals(run.phase)) {
                throw new IllegalArgumentException("Run " + (run == null ? row.runId : run.uuid) + " is still in progress; wait for it to finish");
            }
            boolean gone;
            if (ResourceKind.VLAN_LEASE.db().equals(row.kind)) {
                for (ResourceRow other : store.openResources(run.id)) {
                    if (other.id != row.id) {
                        throw new IllegalArgumentException("Clear the other leftovers of this run first (" + other.kind + " " + other.extRef + ")");
                    }
                }
                reaping.releaseLease(run.id, run.vlan);
                gone = true;
            } else {
                gone = reaping.reapOne(row);
            }
            history.record("run", run.uuid, "ORPHAN_PURGE", (gone ? "Cleared " : "Could not clear ") + row.kind + " " + row.extRef + " by an admin", userId);
            if (store.openResources(run.id).isEmpty()) {
                Run fresh = store.findRun(run.id);
                fresh.released = true;
                fresh.status = StatusRules.status(Phase.DONE, Result.parse(fresh.result), fresh.teardownIncomplete, true, false).label();
                store.saveRun(fresh);
            }
            return gone;
        }
        for (OrphanScanner s : services.scanners()) {
            for (OrphanRef o : s.scan(new HashSet<>())) {
                String scanId = o.id != null && o.id.startsWith("scan:") ? o.id : "scan:" + o.id;
                if (scanId.equals(id)) {
                    boolean gone = s.purge(o);
                    history.record("orphan", StringUtils.abbreviate(scanId, 60), "ORPHAN_PURGE", (gone ? "Deleted " : "Could not delete ") + o.kind + " " + o.extRef
                            + " by an admin", userId);
                    return gone;
                }
            }
        }
        throw new IllegalArgumentException("Orphan " + id + " is not listed (it may have been cleared already)");
    }

    /** One sweeper pass. */
    public void sweepOnce() {
        for (Run run : store.terminalRunsWithOpenResources()) {
            try {
                reaping.reapAllButLease(run.id);
            } catch (RuntimeException e) {
                LOG.warn("Sweeper retry for run {} failed: {}", run.uuid, e.getMessage());
            }
        }
        EngineSettings cfg = settings.current();
        boolean delete = "delete".equalsIgnoreCase(cfg.sweeperMode);
        Instant cutoff = clock.instant().minus(Duration.ofMinutes(cfg.sweeperGraceMinutes));
        for (OrphanRef o : list()) {
            String key = "orphan:" + o.id;
            if (store.alertState(key) == null) {
                store.setAlertState(key, "FAULT", clock.instant());
                alerts.raise("Recovery Labs: orphan " + o.kind + " " + o.extRef, o.reason + (delete ? "" : " (sweeper is in alert mode; nothing was deleted)"));
            }
            boolean quarantinedLease = ResourceKind.VLAN_LEASE.db().equals(o.kind);
            if (delete && o.allMarkers && !quarantinedLease && o.age != null && o.age.isBefore(cutoff)) {
                try {
                    purge(o.id, null);
                } catch (RuntimeException e) {
                    LOG.warn("Sweeper could not delete orphan {}: {}", o.id, e.getMessage());
                }
            }
        }
    }
}
