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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** An in-memory {@link TargetStore}. */
public class MemTargetStore implements TargetStore {
    final Map<Long, TargetRow> rows = new LinkedHashMap<>();
    final java.util.Set<Long> inUse = new java.util.HashSet<>();
    private long next = 1;

    @Override
    public List<TargetRow> list() {
        return new ArrayList<>(rows.values());
    }

    @Override
    public TargetRow find(long id) {
        return rows.get(id);
    }

    @Override
    public TargetRow findByUuid(String uuid) {
        return rows.values().stream().filter(r -> uuid.equals(r.uuid)).findFirst().orElse(null);
    }

    @Override
    public long insert(TargetRow t) {
        t.id = next++;
        t.uuid = UUID.randomUUID().toString();
        t.created = Instant.now();
        rows.put(t.id, t);
        return t.id;
    }

    @Override
    public void save(TargetRow t) {
        rows.put(t.id, t);
    }

    @Override
    public void delete(long id) {
        rows.remove(id);
    }

    final Map<String, Long> workers = new LinkedHashMap<>();

    @Override
    public Long workerIdByUuid(String uuid) {
        return workers.get(uuid);
    }

    @Override
    public String workerUuid(long id) {
        return workers.entrySet().stream().filter(e -> e.getValue() == id).map(Map.Entry::getKey).findFirst().orElse(null);
    }

    @Override
    public boolean inUse(long id) {
        return inUse.contains(id);
    }
}
