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
package org.apache.cloudstack.halopsa.core.client;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Access tokens keyed by {@link HaloConnection#tokenKey()}. A refresh happens 60 s before expiry and only one thread refreshes per key
 * (single flight). Shared by the saved provider and by a provider that is only being tested.
 */
public class HaloTokenCache {
    /** Fetches a fresh token for the connection. */
    public interface Fetcher {
        Fetched fetch(HaloConnection c) throws Exception;
    }

    public static class Fetched {
        final String token;
        final long expiresInSeconds;

        public Fetched(String token, long expiresInSeconds) {
            this.token = token;
            this.expiresInSeconds = expiresInSeconds;
        }
    }

    private static class Entry {
        volatile String token;
        volatile long expiresAtMs;
    }

    private static final long REFRESH_MARGIN_MS = 60_000L;

    private final ConcurrentMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final LongSupplier clock;
    private final AtomicLong fetches = new AtomicLong();

    public HaloTokenCache() {
        this(System::currentTimeMillis);
    }

    public HaloTokenCache(LongSupplier clock) {
        this.clock = clock;
    }

    public String token(HaloConnection c, Fetcher fetcher) throws Exception {
        Entry e = entries.computeIfAbsent(c.tokenKey(), k -> new Entry());
        if (e.token != null && clock.getAsLong() < e.expiresAtMs - REFRESH_MARGIN_MS) {
            return e.token;
        }
        synchronized (e) {
            if (e.token != null && clock.getAsLong() < e.expiresAtMs - REFRESH_MARGIN_MS) {
                return e.token;
            }
            Fetched f = fetcher.fetch(c);
            fetches.incrementAndGet();
            e.token = f.token;
            e.expiresAtMs = clock.getAsLong() + f.expiresInSeconds * 1000L;
            return e.token;
        }
    }

    /** Drops the cached token after a 401. */
    public void invalidate(HaloConnection c) {
        Entry e = entries.get(c.tokenKey());
        if (e != null) {
            synchronized (e) {
                e.token = null;
                e.expiresAtMs = 0;
            }
        }
    }

    /** Number of token requests made so far (tests and metrics). */
    public long fetchCount() {
        return fetches.get();
    }
}
