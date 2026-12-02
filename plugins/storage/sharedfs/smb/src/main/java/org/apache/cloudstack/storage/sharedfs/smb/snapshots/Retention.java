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
package org.apache.cloudstack.storage.sharedfs.smb.snapshots;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which scheduled snapshots a prune deletes (DESIGN 8.1). A scheduled snapshot is kept when it is among the newest {@code keepHourly}, or it is the
 * last one of one of the newest {@code keepDaily} days, or the last one of one of the newest {@code keepWeekly} weeks (AWST by default, Monday first).
 * The weekly copy is therefore the last successful scheduled snapshot of the week, normally Friday 17:00. Manual snapshots are never selected.
 * If the kept set is larger than {@code maxKeep} (the limit was lowered) the oldest are dropped.
 */
public final class Retention {
    private Retention() {
    }

    /** What the pruner needs to know of a snapshot. */
    public static final class Item {
        public final String token;
        public final Instant time;

        public Item(String token, Instant time) {
            this.token = token;
            this.time = time;
        }
    }

    /** The tokens to delete, oldest first. {@code scheduled} holds only the ready scheduled snapshots. */
    public static List<String> toDelete(List<Item> scheduled, SnapshotPolicy p, int maxKeep) {
        List<Item> newestFirst = new ArrayList<>(scheduled);
        newestFirst.sort(Comparator.comparing((Item i) -> i.time).reversed());
        ZoneId zone = p.zone();
        Set<String> keep = new HashSet<>();
        for (int i = 0; i < Math.min(p.keepHourly, newestFirst.size()); i++) {
            keep.add(newestFirst.get(i).token);
        }
        keepLastOf(newestFirst, p.keepDaily, keep, t -> SnapshotSchedule.dayKey(t, zone));
        keepLastOf(newestFirst, p.keepWeekly, keep, t -> SnapshotSchedule.weekKey(t, zone));
        List<Item> kept = new ArrayList<>();
        for (Item i : newestFirst) {
            if (keep.contains(i.token)) {
                kept.add(i);
            }
        }
        int cap = Math.min(maxKeep, 64);
        for (int i = cap; i < kept.size(); i++) {
            keep.remove(kept.get(i).token);
        }
        List<String> out = new ArrayList<>();
        for (int i = newestFirst.size() - 1; i >= 0; i--) {
            if (!keep.contains(newestFirst.get(i).token)) {
                out.add(newestFirst.get(i).token);
            }
        }
        return out;
    }

    private interface Key {
        long of(Instant t);
    }

    /** Keeps the newest snapshot of each of the {@code count} newest distinct keys (days or weeks). */
    private static void keepLastOf(List<Item> newestFirst, int count, Set<String> keep, Key key) {
        Map<Long, Item> lastOfKey = new LinkedHashMap<>();
        for (Item i : newestFirst) {
            lastOfKey.putIfAbsent(key.of(i.time), i);
            if (lastOfKey.size() >= count) {
                break;
            }
        }
        if (count <= 0) {
            return;
        }
        for (Item i : lastOfKey.values()) {
            keep.add(i.token);
        }
    }
}
