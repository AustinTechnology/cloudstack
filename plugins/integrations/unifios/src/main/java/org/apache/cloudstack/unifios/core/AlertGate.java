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

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Decides when alert 124 fires (DESIGN 9). The previous status is held in memory only and seeded on the first evaluation without alerting, so a
 * management-server restart never floods. At most one alert per controller per status per hour.
 */
public final class AlertGate {
    public enum Decision {
        NONE, FAULT, RECOVERY
    }

    private static final Duration FLAP = Duration.ofHours(1);
    private final Map<String, Status> last = new HashMap<>();
    private final Map<String, Instant> lastAlert = new HashMap<>();

    /** A transition of one controller's status. */
    public synchronized Decision onStatus(String key, Status now, Instant at) {
        Status prev = last.put(key, now);
        if (prev == null || prev == now) {
            return Decision.NONE;
        }
        if (now == Status.RUNNING && prev.isFault()) {
            return Decision.RECOVERY;
        }
        if (now.isFault() && throttle(key + "/" + now.name(), at)) {
            return Decision.FAULT;
        }
        return Decision.NONE;
    }

    /** True at most once per hour for a key (cluster-level and one-off alerts). */
    public synchronized boolean throttle(String key, Instant at) {
        Instant prev = lastAlert.get(key);
        if (prev != null && Duration.between(prev, at).compareTo(FLAP) < 0) {
            return false;
        }
        lastAlert.put(key, at);
        return true;
    }

    public synchronized void forget(String key) {
        last.remove(key);
    }
}
