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
package org.apache.cloudstack.unifios.billing;

import java.time.Instant;
import java.util.Set;

/** The frozen-snapshot table behind {@code applied()} (DESIGN 8.3). */
public interface SnapshotStore {

    /** A stored snapshot. {@code appliedAt} is null until HaloPSA has applied it live. */
    final class Stored {
        public final String key;
        public final String periodKey;
        public final Instant from;
        public final Instant to;
        public final String appliedRunUuid;
        public final Instant appliedAt;
        public final Set<Long> domainIds;

        public Stored(String key, String periodKey, Instant from, Instant to, String appliedRunUuid, Instant appliedAt, Set<Long> domainIds) {
            this.key = key;
            this.periodKey = periodKey;
            this.from = from;
            this.to = to;
            this.appliedRunUuid = appliedRunUuid;
            this.appliedAt = appliedAt;
            this.domainIds = domainIds;
        }
    }

    /** Null when the key is unknown. */
    Stored find(String key);

    /** Records the snapshot unless the key is already there. */
    void saveIfAbsent(String key, String periodKey, Instant from, Instant to, String rowsJson);

    /** Marks it applied (the first run and time win) and stores the union of domains. */
    void markApplied(String key, String runUuid, Set<Long> domainIds);
}
