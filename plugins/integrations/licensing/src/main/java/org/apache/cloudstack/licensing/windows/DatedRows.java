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
package org.apache.cloudstack.licensing.windows;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bookkeeping for dated rows that are ended or withdrawn, never edited (class overrides and host profiles). {@code valid_to} is the first day a row no
 * longer applies. Pure, so the plans are unit tested without a database.
 */
final class DatedRows {
    private DatedRows() {
    }

    /** One stored row of a key (a VM or a host). */
    static final class Span {
        final long id;
        final LocalDate from;
        final LocalDate to;

        Span(long id, LocalDate from, LocalDate to) {
            this.id = id;
            this.from = from;
            this.to = to;
        }

        boolean covers(LocalDate day) {
            return !from.isAfter(day) && (to == null || to.isAfter(day));
        }
    }

    /** What to do to the stored rows: end rows at a day, withdraw rows (soft remove), and the end day of the row to insert. */
    static final class Plan {
        final Map<Long, LocalDate> endAt = new LinkedHashMap<>();
        final List<Long> withdraw = new ArrayList<>();
        LocalDate newTo;

        int touched() {
            return endAt.size() + withdraw.size();
        }
    }

    /**
     * A new row from {@code from} (to {@code to}, or open): the row covering {@code from} ends there (withdrawn when it starts on {@code from}), and the
     * new row stops where the next later row starts, so rows never overlap.
     */
    static Plan planSet(List<Span> rows, LocalDate from, LocalDate to) {
        Plan p = new Plan();
        LocalDate next = null;
        for (Span s : rows) {
            if (s.covers(from)) {
                if (s.from.equals(from)) {
                    p.withdraw.add(s.id);
                } else {
                    p.endAt.put(s.id, from);
                }
            } else if (s.from.isAfter(from) && (next == null || s.from.isBefore(next))) {
                next = s.from;
            }
        }
        p.newTo = to;
        if (next != null && (to == null || next.isBefore(to))) {
            p.newTo = next;
        }
        return p;
    }

    /** Stops applying from {@code from}: the covering row ends there (withdrawn when it starts on {@code from}); rows that start later are withdrawn. */
    static Plan planClear(List<Span> rows, LocalDate from) {
        Plan p = new Plan();
        for (Span s : rows) {
            if (s.covers(from)) {
                if (s.from.equals(from)) {
                    p.withdraw.add(s.id);
                } else {
                    p.endAt.put(s.id, from);
                }
            } else if (s.from.isAfter(from)) {
                p.withdraw.add(s.id);
            }
        }
        return p;
    }
}
