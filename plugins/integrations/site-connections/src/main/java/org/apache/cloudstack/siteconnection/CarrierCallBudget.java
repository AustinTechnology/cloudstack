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
package org.apache.cloudstack.siteconnection;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * One sliding 60-second window of carrier calls per provider (Voice DESIGN 21.3a). The monitor and address lookups share it: a lookup is
 * refused once lookups alone hold {@code lookupPerMinute} slots or the window is full; the monitor takes what is left and defers the rest to
 * its next pass. Nothing queues or retries here.
 */
public class CarrierCallBudget {
    static final long WINDOW_MS = 60_000L;

    private final LongSupplier clock;
    /** provider id -> calls in the window, oldest first: {time, 1 for a lookup else 0}. */
    private final Map<Long, Deque<long[]>> calls = new HashMap<>();

    public CarrierCallBudget(LongSupplier clock) {
        this.clock = clock;
    }

    public CarrierCallBudget() {
        this(System::currentTimeMillis);
    }

    private Deque<long[]> window(long providerId, long now) {
        Deque<long[]> d = calls.computeIfAbsent(providerId, k -> new ArrayDeque<>());
        while (!d.isEmpty() && now - d.peekFirst()[0] >= WINDOW_MS) {
            d.pollFirst();
        }
        return d;
    }

    private static int lookups(Deque<long[]> d) {
        int n = 0;
        for (long[] c : d) {
            n += (int) c[1];
        }
        return n;
    }

    /** Takes a slot when one is free. {@code perMinute} caps all calls of the provider, {@code lookupPerMinute} the lookups among them. */
    public synchronized boolean tryCall(long providerId, boolean lookup, int perMinute, int lookupPerMinute) {
        long now = clock.getAsLong();
        Deque<long[]> d = window(providerId, now);
        if (d.size() >= Math.max(1, perMinute)) {
            return false;
        }
        if (lookup && lookups(d) >= Math.max(0, lookupPerMinute)) {
            return false;
        }
        d.addLast(new long[] {now, lookup ? 1 : 0});
        return true;
    }

    /** Seconds until a lookup could get a slot (at least 1). */
    public synchronized int secondsUntilLookup(long providerId, int perMinute, int lookupPerMinute) {
        long now = clock.getAsLong();
        Deque<long[]> d = window(providerId, now);
        long wait = 0;
        if (d.size() >= Math.max(1, perMinute) && !d.isEmpty()) {
            wait = Math.max(wait, d.peekFirst()[0] + WINDOW_MS - now);
        }
        if (lookups(d) >= Math.max(0, lookupPerMinute)) {
            Iterator<long[]> it = d.iterator();
            while (it.hasNext()) {
                long[] c = it.next();
                if (c[1] == 1) {
                    wait = Math.max(wait, c[0] + WINDOW_MS - now);
                    break;
                }
            }
        }
        return (int) Math.max(1, (wait + 999) / 1000);
    }
}
