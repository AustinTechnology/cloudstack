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
package org.apache.cloudstack.recoverylabs.reports;

import java.util.Map;

import org.apache.cloudstack.recoverylabs.core.RlDb;
import org.apache.cloudstack.recoverylabs.core.RlDb.Row;
import org.apache.cloudstack.recoverylabs.reports.ReportData.Artefact;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * {@link EvidenceIndex} over the evidence lane's {@code rl_evidence} and {@code rl_worker} tables (40-evidence.sql), read only and tolerant: a missing
 * table or an unknown id gives a "not found" artefact and the report says so, it never fails the report.
 */
public class JdbcEvidenceIndex implements EvidenceIndex {
    private static final Logger LOG = LogManager.getLogger(JdbcEvidenceIndex.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final String Q_EVIDENCE = "SELECT uuid, name, object_key, sha256, size, method, meta, captured, purged FROM cloud.rl_evidence WHERE uuid = ?";
    static final String Q_WORKER = "SELECT pyz_sha256, running_pyz_sha256 FROM cloud.rl_worker WHERE uuid = ? OR name = ? ORDER BY id DESC LIMIT 1";

    @Override
    public Artefact find(String id) {
        Artefact a = new Artefact();
        a.id = id;
        try {
            Row r = RlDb.queryOne(Q_EVIDENCE, id);
            if (r == null) {
                return a;
            }
            a.found = true;
            a.name = r.str("name");
            a.key = r.str("object_key");
            a.sha256 = r.str("sha256");
            a.size = r.lng("size", 0);
            a.method = r.str("method");
            a.captured = r.instant("captured");
            a.purged = r.instant("purged") != null;
            String meta = r.str("meta");
            if (meta != null && !meta.isEmpty()) {
                Map<?, ?> m = MAPPER.readValue(meta, Map.class);
                Object path = m.get("path");
                Object mtime = m.get("mtime");
                Object method = m.get("method");
                a.path = path == null ? null : path.toString();
                a.mtime = mtime == null ? null : mtime.toString();
                if (a.method == null && method != null) {
                    a.method = method.toString();
                }
            }
        } catch (Exception e) {
            LOG.debug("Evidence {} is not readable for a report: {}", id, e.getMessage());
        }
        return a;
    }

    @Override
    public String workerPyz(String worker) {
        if (worker == null || worker.isEmpty()) {
            return null;
        }
        try {
            Row r = RlDb.queryOne(Q_WORKER, worker, worker);
            if (r == null) {
                return null;
            }
            return r.str("running_pyz_sha256") != null ? r.str("running_pyz_sha256") : r.str("pyz_sha256");
        } catch (RuntimeException e) {
            LOG.debug("Worker {} is not readable for a report: {}", worker, e.getMessage());
            return null;
        }
    }
}
