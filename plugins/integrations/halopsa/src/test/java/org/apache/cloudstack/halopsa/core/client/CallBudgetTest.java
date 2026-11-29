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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.concurrent.atomic.AtomicLong;

import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.HaloBudgetException;
import org.junit.Test;

public class CallBudgetTest {

    @Test
    public void pollsLeaveTheInteractiveReserveAndSkipRatherThanWaitForever() {
        AtomicLong now = new AtomicLong(0);
        // 60/min = 1 per second, burst 10, reserve 2: a poll can take 8 slots at once, then needs the bucket to refill past 3
        CallBudget b = new CallBudget(() -> 60, 10, now::get, ms -> now.addAndGet(ms));
        for (int i = 0; i < 8; i++) {
            b.acquire(CallClass.POLL, 0);
        }
        try {
            b.acquire(CallClass.POLL, 0);
            fail("the reserve belongs to interactive calls");
        } catch (HaloBudgetException e) {
            assertTrue(e.getMessage().contains("budget"));
        }
        // an interactive call still gets through at once
        b.acquire(CallClass.INTERACTIVE, 0);
        // and a poll that may wait 10 s gets a slot after the bucket refills
        long t0 = now.get();
        b.acquire(CallClass.POLL, 10_000);
        assertTrue(now.get() - t0 <= 10_000);
    }

    @Test
    public void budgetTimeoutIsRespected() {
        AtomicLong now = new AtomicLong(0);
        CallBudget b = new CallBudget(() -> 1, 2, now::get, ms -> now.addAndGet(ms));
        b.acquire(CallClass.INTERACTIVE, 0);
        b.acquire(CallClass.INTERACTIVE, 0);
        try {
            b.acquire(CallClass.INTERACTIVE, 1_000);
            fail();
        } catch (HaloBudgetException e) {
            assertEquals(0, now.get());
        }
    }
}
