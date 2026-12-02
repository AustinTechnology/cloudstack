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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Instant;

import org.apache.cloudstack.unifios.core.AlertGate.Decision;
import org.junit.Test;

/** DESIGN 9: alert 124 fires on transitions only, never on the first evaluation after a restart, and at most once an hour per status. */
public class AlertGateTest {
    private static final Instant T0 = Instant.parse("2026-12-02T00:00:00Z");

    @Test
    public void theFirstEvaluationNeverAlertsWhateverTheStatus() {
        AlertGate g = new AlertGate();
        assertEquals(Decision.NONE, g.onStatus("a", Status.ERROR, T0));
        assertEquals(Decision.NONE, g.onStatus("b", Status.DEGRADED, T0));
        assertEquals(Decision.NONE, g.onStatus("c", Status.RUNNING, T0));
    }

    @Test
    public void intoDegradedOrErrorAlertsAndRecoveryAlertsOnce() {
        AlertGate g = new AlertGate();
        g.onStatus("a", Status.RUNNING, T0);
        assertEquals(Decision.FAULT, g.onStatus("a", Status.DEGRADED, T0.plusSeconds(30)));
        assertEquals(Decision.NONE, g.onStatus("a", Status.DEGRADED, T0.plusSeconds(60)));
        assertEquals(Decision.RECOVERY, g.onStatus("a", Status.RUNNING, T0.plusSeconds(90)));
        assertEquals(Decision.NONE, g.onStatus("a", Status.RUNNING, T0.plusSeconds(120)));
    }

    @Test
    public void ordinaryTransitionsAreSilent() {
        AlertGate g = new AlertGate();
        g.onStatus("a", Status.CREATING, T0);
        assertEquals(Decision.NONE, g.onStatus("a", Status.STARTING, T0.plusSeconds(30)));
        assertEquals(Decision.NONE, g.onStatus("a", Status.RUNNING, T0.plusSeconds(60)));
        assertEquals(Decision.NONE, g.onStatus("a", Status.UPDATING, T0.plusSeconds(90)));
        assertEquals(Decision.NONE, g.onStatus("a", Status.SETUP_REQUIRED, T0.plusSeconds(120)));
        assertEquals(Decision.NONE, g.onStatus("a", Status.STOPPED, T0.plusSeconds(150)));
    }

    @Test
    public void flapsAreLimitedToOneAlertPerControllerPerStatusPerHour() {
        AlertGate g = new AlertGate();
        g.onStatus("a", Status.RUNNING, T0);
        assertEquals(Decision.FAULT, g.onStatus("a", Status.DEGRADED, T0.plusSeconds(10)));
        g.onStatus("a", Status.RUNNING, T0.plusSeconds(20));
        assertEquals("second Degraded within the hour", Decision.NONE, g.onStatus("a", Status.DEGRADED, T0.plusSeconds(30)));
        g.onStatus("a", Status.RUNNING, T0.plusSeconds(40));
        assertEquals("a different status is its own bucket", Decision.FAULT, g.onStatus("a", Status.ERROR, T0.plusSeconds(50)));
        g.onStatus("a", Status.RUNNING, T0.plusSeconds(60));
        assertEquals(Decision.FAULT, g.onStatus("a", Status.DEGRADED, T0.plusSeconds(3700)));
    }

    @Test
    public void controllersAreIndependent() {
        AlertGate g = new AlertGate();
        g.onStatus("a", Status.RUNNING, T0);
        g.onStatus("b", Status.RUNNING, T0);
        assertEquals(Decision.FAULT, g.onStatus("a", Status.ERROR, T0.plusSeconds(1)));
        assertEquals(Decision.FAULT, g.onStatus("b", Status.ERROR, T0.plusSeconds(1)));
    }

    @Test
    public void oneOffAlertsAreThrottledPerKey() {
        AlertGate g = new AlertGate();
        assertTrue(g.throttle("cluster-down/x", T0));
        assertFalse(g.throttle("cluster-down/x", T0.plusSeconds(600)));
        assertTrue(g.throttle("cluster-down/y", T0.plusSeconds(600)));
        assertTrue(g.throttle("cluster-down/x", T0.plusSeconds(3601)));
    }

    @Test
    public void aRestartForgetsEverythingSoNothingFloods() {
        AlertGate fresh = new AlertGate();
        assertEquals(Decision.NONE, fresh.onStatus("a", Status.ERROR, T0));
    }
}
