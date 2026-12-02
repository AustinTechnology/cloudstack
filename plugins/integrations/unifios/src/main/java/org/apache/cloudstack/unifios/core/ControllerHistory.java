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
package org.apache.cloudstack.unifios.core;

import java.time.Instant;
import java.util.List;

/**
 * The read-only interface the billing lane uses (DESIGN 10.2): controllers, their lifecycle events and the size offerings. Core implements it over
 * JDBC; billing must not write through it.
 */
public interface ControllerHistory {

    /** A lifecycle event row. */
    final class EventRow {
        public final long id;
        public final long controllerId;
        public final Instant created;
        public final String type;
        public final String description;

        public EventRow(long id, long controllerId, Instant created, String type, String description) {
            this.id = id;
            this.controllerId = controllerId;
            this.created = created;
            this.type = type;
            this.description = description;
        }
    }

    /** Every controller ever created, purged ones included, oldest first. */
    List<ControllerRow> controllers();

    /** Events with an id above {@code afterId}, oldest first, at most {@code limit}. */
    List<EventRow> eventsAfter(long afterId, int limit);

    /** Every offering that is not hard-deleted. */
    List<OfferingRow> offerings();
}
