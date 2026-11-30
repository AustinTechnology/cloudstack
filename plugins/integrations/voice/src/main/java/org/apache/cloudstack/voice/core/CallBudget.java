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
package org.apache.cloudstack.voice.core;

import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

import org.apache.cloudstack.voice.carrier.otw.OtwSession;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.VoiceBudgetException;

/**
 * Per-provider request budget (DESIGN 3.3): a token bucket of {@code perMinute} that pollers and user actions share. Pollers need more than one
 * token to proceed, which keeps a reserve for users: user actions never wait behind nightly work.
 * Priority order is USER_WRITE, USER_READ, REGISTRATIONS, LIST, NIGHTLY.
 */
public class CallBudget implements OtwSession.Budget {
    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    private final IntSupplier perMinute;
    private final LongSupplier clock;
    private final Sleeper sleeper;
    private double tokens;
    private long lastMs;
    private int granted;

    public CallBudget(IntSupplier perMinute, LongSupplier clock, Sleeper sleeper) {
        this.perMinute = perMinute;
        this.clock = clock;
        this.sleeper = sleeper;
        this.tokens = Math.max(1, perMinute.getAsInt());
        this.lastMs = clock.getAsLong();
    }

    public CallBudget(IntSupplier perMinute) {
        this(perMinute, System::currentTimeMillis, Thread::sleep);
    }

    private int burst() {
        return Math.max(1, perMinute.getAsInt());
    }

    private void refill() {
        long now = clock.getAsLong();
        double rate = burst() / 60000.0;
        tokens = Math.min(burst(), tokens + (now - lastMs) * rate);
        lastMs = now;
    }

    /** Tokens that must be available before this class of caller may take one. */
    double needed(CallPriority p) {
        switch (p) {
            case USER_WRITE:
            case USER_READ:
                return 1.0;
            case REGISTRATIONS:
                return 1.0 + burst() * 0.2;
            case LIST:
                return 1.0 + burst() * 0.3;
            default:
                return 1.0 + burst() * 0.5;
        }
    }

    static long maxWaitMs(CallPriority p) {
        switch (p) {
            case USER_WRITE:
            case USER_READ:
                return 30_000L;
            case REGISTRATIONS:
                return 5_000L;
            case LIST:
                return 15_000L;
            default:
                return 60_000L;
        }
    }

    synchronized double waitMsFor(CallPriority p) {
        refill();
        double need = needed(p);
        if (tokens >= need) {
            tokens -= 1.0;
            granted++;
            return 0;
        }
        return (need - tokens) / (burst() / 60000.0);
    }

    @Override
    public void acquire(CallPriority p) {
        long deadline = clock.getAsLong() + maxWaitMs(p);
        while (true) {
            double wait = waitMsFor(p);
            if (wait <= 0) {
                return;
            }
            if (wait > deadline - clock.getAsLong()) {
                throw new VoiceBudgetException("OTW call budget exhausted for " + p + " calls");
            }
            try {
                sleeper.sleep((long) Math.ceil(wait));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new VoiceBudgetException("Interrupted while waiting for an OTW call slot");
            }
        }
    }

    public synchronized int granted() {
        return granted;
    }
}
