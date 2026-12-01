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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

/** The shared per-provider minute (Voice DESIGN 21.3a): lookups go first up to their cap, the monitor gets the rest, slots free after 60 s. */
public class CarrierCallBudgetTest {

    @Test
    public void lookupsAreCappedTheMonitorTakesTheRestAndTheWindowSlides() {
        AtomicLong now = new AtomicLong(1_000_000);
        CarrierCallBudget b = new CarrierCallBudget(now::get);
        for (int i = 0; i < 5; i++) {
            assertTrue(b.tryCall(1, true, 15, 5));
        }
        assertFalse("the sixth lookup in a minute is refused", b.tryCall(1, true, 15, 5));
        assertEquals(60, b.secondsUntilLookup(1, 15, 5));
        for (int i = 0; i < 10; i++) {
            assertTrue(b.tryCall(1, false, 15, 5));
        }
        assertFalse("the monitor stops at the provider total", b.tryCall(1, false, 15, 5));
        assertTrue("another provider has its own minute", b.tryCall(2, true, 15, 5));
        now.addAndGet(60_000);
        assertTrue(b.tryCall(1, true, 15, 5));
    }
}
