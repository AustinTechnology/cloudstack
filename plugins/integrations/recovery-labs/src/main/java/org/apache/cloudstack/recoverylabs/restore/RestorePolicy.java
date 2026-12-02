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

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;

/** Picks the restore point for a job's policy: {@code latest}, {@code latest_older_than:<hours>} or {@code fixed:<id>} (DESIGN 3.4). */
public final class RestorePolicy {
    private RestorePolicy() {
    }

    /** Veeam's {@code creationTime} carries the VBR's offset ({@code +08:00}); null when it cannot be read. */
    public static Instant time(String s) {
        if (StringUtils.isBlank(s)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (RuntimeException e) {
            try {
                return Instant.parse(s);
            } catch (RuntimeException e2) {
                return null;
            }
        }
    }

    /** @return the chosen point, or null when the object has none that fits the policy */
    public static RestorePointRef pick(List<VbrRestClient.RestorePoint> points, String policy, String backupObjectRef, Instant now) {
        List<VbrRestClient.RestorePoint> sorted = new ArrayList<>(points);
        sorted.sort(Comparator.comparing((VbrRestClient.RestorePoint p) -> time(p.creationTime), Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
        String p = StringUtils.defaultIfBlank(policy, "latest").trim();
        VbrRestClient.RestorePoint chosen = null;
        if (p.equals("latest")) {
            chosen = sorted.isEmpty() ? null : sorted.get(0);
        } else if (p.startsWith("latest_older_than:")) {
            long hours;
            try {
                hours = Long.parseLong(p.substring("latest_older_than:".length()).trim());
            } catch (NumberFormatException e) {
                throw new CloudRuntimeException("Unknown restore point policy " + p);
            }
            Instant cutoff = now.minusSeconds(hours * 3600);
            for (VbrRestClient.RestorePoint x : sorted) {
                Instant t = time(x.creationTime);
                if (t != null && !t.isAfter(cutoff)) {
                    chosen = x;
                    break;
                }
            }
        } else if (p.startsWith("fixed:")) {
            String id = p.substring("fixed:".length()).trim();
            for (VbrRestClient.RestorePoint x : sorted) {
                if (id.equalsIgnoreCase(x.id)) {
                    chosen = x;
                    break;
                }
            }
        } else {
            throw new CloudRuntimeException("Unknown restore point policy " + p);
        }
        return chosen == null ? null : new RestorePointRef(chosen.id, time(chosen.creationTime), backupObjectRef);
    }
}
