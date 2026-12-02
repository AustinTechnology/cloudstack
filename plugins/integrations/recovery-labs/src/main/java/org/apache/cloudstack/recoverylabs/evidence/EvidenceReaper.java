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

import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.evidence.EvidenceModel.WorkerRow;
import org.apache.cloudstack.recoverylabs.spi.ResourceReaper;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Reaper for {@code rbd_clone} and {@code worker_mount} (the {@code rl-<run>-<vm>-ev} clone, its {@code qemu-nbd} and mount). The worker tears down
 * everything it journalled under the id and reports what is still there; this returns true only when nothing is. Extra refs written by the collector
 * are {@code <worker id>|<id>} for a mount and {@code <worker id>|<id>|<pool>} for a clone.
 */
public class EvidenceReaper implements ResourceReaper {
    private static final Logger LOG = LogManager.getLogger(EvidenceReaper.class);

    @Inject
    private WorkerRegistry workers;

    public EvidenceReaper() {
    }

    public EvidenceReaper(WorkerRegistry workers) {
        this.workers = workers;
    }

    @Override
    public boolean handles(ResourceKind kind) {
        return kind == ResourceKind.RBD_CLONE || kind == ResourceKind.WORKER_MOUNT;
    }

    @Override
    public boolean delete(ResourceRow row) {
        String[] p = StringUtils.defaultString(row.extRef).split("\\|");
        if (p.length < 2 || !StringUtils.isNumeric(p[0])) {
            LOG.warn("Evidence resource {} has an unusable reference", row.id);
            return false;
        }
        WorkerRow w = workers.find(p[0]);
        if (w == null) {
            LOG.warn("Evidence resource {}: worker {} no longer exists, so its mount cannot be checked", row.id, p[0]);
            return false;
        }
        Map<String, Object> req = WorkerRegistry.request("cleanup");
        req.put("id", p[1]);
        if (p.length > 2 && ResourceKind.RBD_CLONE.db().equals(row.kind)) {
            req.put("clone", p[2] + "/" + p[1]);
        }
        try {
            Map<String, Object> res = workers.call(w, req, 120_000);
            Object remaining = res.get("remaining");
            return remaining instanceof java.util.List && ((java.util.List<?>) remaining).isEmpty();
        } catch (RuntimeException e) {
            LOG.warn("Evidence cleanup of {} on worker {} failed: {}", p[1], w.name, e.getMessage());
            return false;
        }
    }
}
