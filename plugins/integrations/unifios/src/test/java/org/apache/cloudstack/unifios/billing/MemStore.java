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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class MemStore implements SnapshotStore {
    final Map<String, Stored> rows = new HashMap<>();
    int saves;
    int applies;

    @Override
    public Stored find(String key) {
        return rows.get(key);
    }

    @Override
    public void saveIfAbsent(String key, String periodKey, Instant from, Instant to, String rowsJson) {
        saves++;
        rows.putIfAbsent(key, new Stored(key, periodKey, from, to, null, null, new HashSet<>()));
    }

    @Override
    public void markApplied(String key, String runUuid, Set<Long> domainIds) {
        applies++;
        Stored s = rows.get(key);
        rows.put(key, new Stored(key, s.periodKey, s.from, s.to, s.appliedRunUuid != null ? s.appliedRunUuid : runUuid, s.appliedAt != null ? s.appliedAt : Instant.EPOCH, new HashSet<>(domainIds)));
    }
}
