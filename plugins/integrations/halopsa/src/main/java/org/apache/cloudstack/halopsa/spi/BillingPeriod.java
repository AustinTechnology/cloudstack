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
package org.apache.cloudstack.halopsa.spi;

import java.time.Instant;
import java.util.Objects;

/** A billing period as HaloPSA's run defines it: key {@code halo:2026-12}, {@code [from, to)} in UTC. Voice never defines its own. */
public final class BillingPeriod {
    private final String key;
    private final Instant from;
    private final Instant to;

    public BillingPeriod(String key, Instant from, Instant to) {
        this.key = Objects.requireNonNull(key);
        this.from = Objects.requireNonNull(from);
        this.to = Objects.requireNonNull(to);
    }

    public String key() {
        return key;
    }

    public Instant from() {
        return from;
    }

    public Instant to() {
        return to;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof BillingPeriod)) {
            return false;
        }
        BillingPeriod p = (BillingPeriod) o;
        return key.equals(p.key) && from.equals(p.from) && to.equals(p.to);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, from, to);
    }

    @Override
    public String toString() {
        return key + "[" + from + "," + to + ")";
    }
}
