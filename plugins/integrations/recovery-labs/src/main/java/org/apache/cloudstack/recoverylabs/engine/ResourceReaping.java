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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.cloudstack.recoverylabs.core.RlServices;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.ResourceReaper;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VlanLease;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Walks a run's {@code rl_resource} rows in reverse creation order and deletes each through the lane's {@link ResourceReaper} (DESIGN 4.6). A row
 * stays open until the reaper has read the delete back. The VLAN lease is handled last and separately: it is released only when nothing else of the
 * run is left, and otherwise quarantined, so a leftover VM never meets the next customer.
 */
public class ResourceReaping {
    private static final Logger LOG = LogManager.getLogger(ResourceReaping.class);
    private static final String VLAN = ResourceKind.VLAN_LEASE.db();

    private final RlStore store;
    private final RlServices services;

    public ResourceReaping(RlStore store, RlServices services) {
        this.store = store;
        this.services = services;
    }

    /** Deletes every open row except the VLAN lease. @return the rows that are still open (the lease excluded) */
    public List<ResourceRow> reapAllButLease(long runId) {
        List<ResourceRow> open = new ArrayList<>(store.openResources(runId));
        Collections.reverse(open);
        List<ResourceRow> left = new ArrayList<>();
        for (ResourceRow row : open) {
            if (VLAN.equals(row.kind)) {
                continue;
            }
            if (!reapOne(row)) {
                left.add(row);
            }
        }
        return left;
    }

    /** One row through its reaper. @return true when verified gone */
    public boolean reapOne(ResourceRow row) {
        ResourceKind kind;
        try {
            kind = ResourceKind.parse(row.kind);
        } catch (IllegalArgumentException e) {
            return false;
        }
        ResourceReaper reaper = services.reaperFor(kind);
        if (reaper == null) {
            store.setResourceState(row.id, "failed", "No reaper for " + row.kind + " (its lane is not installed)");
            return false;
        }
        try {
            if (reaper.delete(row)) {
                store.setResourceState(row.id, "deleted", null);
                return true;
            }
            store.setResourceState(row.id, "failed", "Delete could not be read back");
        } catch (RuntimeException e) {
            LOG.warn("Teardown of {} {} failed: {}", row.kind, row.extRef, e.getMessage());
            store.setResourceState(row.id, "failed", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        return false;
    }

    /** The run's open VLAN lease row, or null. */
    public ResourceRow leaseRow(long runId) {
        for (ResourceRow r : store.openResources(runId)) {
            if (VLAN.equals(r.kind)) {
                return r;
            }
        }
        return null;
    }

    /** Releases the lease through the sandbox lane and closes its row. */
    public void releaseLease(long runId, Integer vlan) {
        ResourceRow row = leaseRow(runId);
        if (row == null) {
            return;
        }
        services.network().release(new VlanLease(vlan == null ? 0 : vlan, runId));
        store.setResourceState(row.id, "deleted", null);
    }

    public void quarantineLease(long runId, Integer vlan, String reason) {
        ResourceRow row = leaseRow(runId);
        if (row == null) {
            return;
        }
        try {
            services.network().quarantine(new VlanLease(vlan == null ? 0 : vlan, runId), reason);
        } catch (RuntimeException e) {
            LOG.warn("Could not quarantine the lease of run {}: {}", runId, e.getMessage());
        }
        store.setResourceState(row.id, "created", "quarantined: " + reason);
    }
}
