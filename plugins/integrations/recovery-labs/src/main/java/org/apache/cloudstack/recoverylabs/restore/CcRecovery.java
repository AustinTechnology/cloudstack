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
package org.apache.cloudstack.recoverylabs.restore;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Phase 1b, behind {@code recoverylabs.restore.ccrecovery.enabled} (off): a Cloud Connect tenant's backups are restored from a recovery VBR that holds a
 * copy of the tenant's repository folder (DESIGN 5.2). A job VM of such a source names its backup object as {@code cc:<tenant>/<job>/<vm>}. Before the
 * restore points can be read the recovery VBR rescans its repositories, and the object is found by tenant, job and VM name. Not proven on a real recovery
 * VBR: it needs the recovery VBR infrastructure card, a repository copy and a test tenant.
 */
public final class CcRecovery {
    public static final String SCHEME = "cc:";

    private CcRecovery() {
    }

    public static boolean isCcRef(String ref) {
        return ref != null && ref.startsWith(SCHEME);
    }

    /** Rescans the recovery VBR's repositories and finds the backup object; null when the tenant's copy does not hold it. */
    public static String resolve(VeeamApi api, String ref) {
        String[] part = ref.substring(SCHEME.length()).split("/", 3);
        if (part.length != 3) {
            return null;
        }
        String tenant = part[0];
        String job = part[1];
        String vm = part[2];
        api.rescanRepositories(api.repositoryIds());
        List<String> hits = new ArrayList<>();
        for (JsonNode o : api.backupObjects()) {
            if (!vm.equalsIgnoreCase(o.path("name").asText())) {
                continue;
            }
            String backupName = api.backupName(o.path("backupId").asText());
            if (backupName != null && backupName.toLowerCase().contains(tenant.toLowerCase()) && backupName.toLowerCase().contains(job.toLowerCase())) {
                hits.add(o.path("id").asText());
            }
        }
        return hits.size() == 1 ? hits.get(0) : null;
    }
}
