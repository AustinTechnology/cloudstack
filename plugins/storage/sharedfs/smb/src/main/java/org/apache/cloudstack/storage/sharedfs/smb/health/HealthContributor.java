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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import java.util.List;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAlerts;

/**
 * Extension point for the shares and snapshots lanes: declare a bean of this type and the health lane adds its gauges to {@code /metrics} and
 * evaluates its conditions on every poll (for example {@code fileshares_share_used_bytes}, {@code fileshares_snapshot_last_success_timestamp},
 * or "two consecutive failed scheduled snapshots"). Both methods must be cheap and must not talk to the guest.
 */
public interface HealthContributor {
    /** A gauge line; {@code labels} are extra label name/value pairs after the standard server labels. */
    final class Gauge {
        public final String name;
        public final double value;
        public final String[] labels;

        public Gauge(String name, double value, String... labels) {
            this.name = name;
            this.value = value;
            this.labels = labels;
        }
    }

    /** A watched condition; {@code key} must be unique per thing watched (for example {@code snapshots:<server uuid>}). */
    final class Condition {
        public final String key;
        public final FileSharesAlerts.State state;
        public final String subject;
        public final String body;

        public Condition(String key, FileSharesAlerts.State state, String subject, String body) {
            this.key = key;
            this.state = state;
            this.subject = subject;
            this.body = body;
        }
    }

    default List<Gauge> gauges(HealthTarget target) {
        return List.of();
    }

    default List<Condition> conditions(HealthTarget target) {
        return List.of();
    }
}
