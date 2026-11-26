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

import java.util.Date;
import java.util.List;

import org.apache.cloudstack.siteconnection.SiteConnectionStore.Maintenance;
import org.apache.cloudstack.siteconnection.SiteConnectionStore.State;
import org.junit.Test;

/** The state rules, starting from Unknown so no alert is raised. */
public class SiteConnectionMonitorTest {
    private final SiteConnectionMonitor monitor = new SiteConnectionMonitor(null, null, null, null);
    private final Date now = new Date();

    private SiteConnectionVO conn() {
        SiteConnectionVO c = new SiteConnectionVO(1, "1");
        c.setStatus("active");
        return c;
    }

    private State state(Boolean session, Boolean ping, int failures, Long lastOkAgoMs) {
        State s = new State();
        s.pingTarget = "192.0.2.1";
        s.sessionConnected = session;
        s.pingOk = ping;
        s.pingFailures = failures;
        s.lastPingOk = lastOkAgoMs == null ? null : new Date(now.getTime() - lastOkAgoMs);
        return s;
    }

    @Test
    public void rules() {
        State s = state(true, true, 0, 0L);
        monitor.evaluate(conn(), s, List.of(), now);
        assertEquals("Connected", s.state);

        s = state(false, true, 0, 0L);
        monitor.evaluate(conn(), s, List.of(), now);
        assertEquals("Down", s.state);

        s = state(true, false, 3, 3600_000L);
        monitor.evaluate(conn(), s, List.of(), now);
        assertEquals("Issue", s.state);

        // never answered ping in the last week: a ping failure is not an issue
        s = state(true, false, 10, 8L * 24 * 3600_000L);
        monitor.evaluate(conn(), s, List.of(), now);
        assertEquals("Connected", s.state);

        Maintenance m = new Maintenance();
        m.kind = "Scheduled";
        m.title = "NBN works";
        m.start = new Date(now.getTime() - 60_000);
        m.end = new Date(now.getTime() + 3600_000);
        s = state(false, false, 5, 3600_000L);
        monitor.evaluate(conn(), s, List.of(m), now);
        assertEquals("Maintenance", s.state);

        SiteConnectionVO closed = conn();
        closed.setStatus("unopened");
        s = state(null, null, 0, null);
        monitor.evaluate(closed, s, List.of(), now);
        assertEquals("Inactive", s.state);
    }
}
