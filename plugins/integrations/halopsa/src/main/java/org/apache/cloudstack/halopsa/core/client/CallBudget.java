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

import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloBudgetException;

/**
 * Token bucket shared by all lanes: {@code perMinute} refill, a burst, and 20% of the burst reserved for {@link CallClass#INTERACTIVE}
 * (portal) calls so a poll can never starve a customer.
 */
public class CallBudget {
    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    private static final double RESERVE_FRACTION = 0.2;

    private final IntSupplier perMinute;
    private final int burst;
    private final LongSupplier clock;
    private final Sleeper sleeper;
    private double tokens;
    private long lastMs;

    public CallBudget(IntSupplier perMinute, int burst, LongSupplier clock, Sleeper sleeper) {
        this.perMinute = perMinute;
        this.burst = burst;
        this.clock = clock;
        this.sleeper = sleeper;
        this.tokens = burst;
        this.lastMs = clock.getAsLong();
    }

    private void refill() {
        long now = clock.getAsLong();
        double rate = Math.max(1, perMinute.getAsInt()) / 60000.0;
        tokens = Math.min(burst, tokens + (now - lastMs) * rate);
        lastMs = now;
    }

    private double needed(CallClass c) {
        return c == CallClass.INTERACTIVE ? 1.0 : 1.0 + burst * RESERVE_FRACTION;
    }

    synchronized double waitMsFor(CallClass c) {
        refill();
        double need = needed(c);
        if (tokens >= need) {
            tokens -= 1.0;
            return 0;
        }
        double rate = Math.max(1, perMinute.getAsInt()) / 60000.0;
        return (need - tokens) / rate;
    }

    /** Takes one slot, waiting up to {@code maxWaitMs}; throws {@link HaloBudgetException} when none became free. */
    public void acquire(CallClass c, long maxWaitMs) {
        long deadline = clock.getAsLong() + maxWaitMs;
        while (true) {
            double wait = waitMsFor(c);
            if (wait <= 0) {
                return;
            }
            long remaining = deadline - clock.getAsLong();
            if (wait > remaining) {
                throw new HaloBudgetException("Halo call budget exhausted for " + c + " calls");
            }
            try {
                sleeper.sleep((long) Math.ceil(wait));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new HaloBudgetException("Interrupted while waiting for a Halo call slot");
            }
        }
    }
}
