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
package org.apache.cloudstack.voice.pbx;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.List;

import org.apache.cloudstack.voice.pbx.PbxFakes.Alerts;
import org.apache.cloudstack.voice.pbx.PbxFakes.Clock;
import org.apache.cloudstack.voice.pbx.PbxFakes.History;
import org.apache.cloudstack.voice.pbx.PbxFakes.Pse;
import org.apache.cloudstack.voice.pbx.PbxFakes.Repo;
import org.apache.cloudstack.voice.spi.SyncContext;
import org.apache.cloudstack.voice.yeastar.YeastarException;
import org.apache.cloudstack.voice.yeastar.YeastarReads;
import org.junit.Before;
import org.junit.Test;

/** The 5-minute Yeastar poll: the extension cache, the staggered trunk and system reads, and the health rule of DESIGN 3.4. */
public class PbxPollerTest {
    private Repo repo;
    private Pse pse;
    private History history;
    private Alerts alerts;
    private Clock clock;
    private PbxPoller poller;
    private PbxRow pbx;
    private String cursor;
    private final SyncContext ctx = new SyncContext() {
        @Override
        public String stream() {
            return "pbx";
        }

        @Override
        public long target() {
            return 1;
        }

        @Override
        public String cursor() {
            return cursor;
        }

        @Override
        public void setCursor(String value) {
            cursor = value;
        }
    };

    @Before
    public void setUp() {
        repo = new Repo();
        pse = new Pse();
        history = new History();
        alerts = new Alerts();
        clock = new Clock();
        poller = new PbxPoller(repo, pse, history, alerts, clock::instant);
        pbx = repo.add("PBX1", "vm-1", PbxRow.COMPLETED);
        pbx.hasApiCredentials = true;
        pbx.baseUrl = "https://203.0.113.10:8088";
        YeastarReads.Extension e = new YeastarReads.Extension();
        e.id = 11;
        e.number = "101";
        e.name = "Front Desk";
        e.sipPhoneOnline = true;
        pse.extensions.add(e);
    }

    @Test
    public void onlyPsesWithCredentialsOutsideSetupArePolled() {
        PbxRow inSetup = repo.add("PBX2", "vm-2", PbxRow.RUNNING);
        inSetup.hasApiCredentials = true;
        inSetup.baseUrl = "https://x";
        PbxRow registered = repo.add("PBX3", null, PbxRow.NONE);
        registered.hasApiCredentials = true;
        registered.baseUrl = "https://y";
        PbxRow threeCx = repo.add("PBX4", null, PbxRow.NONE);
        threeCx.kind = "3cx";
        assertEquals(java.util.Arrays.asList(pbx.id, registered.id), poller.targets());
    }

    @Test
    public void theExtensionCacheFillsAndTheTrunkAndSystemReadsAreStaggered() {
        poller.run(ctx);
        assertEquals(1, repo.cache.size());
        assertTrue(repo.cache.get(0).online);
        assertEquals("ok", pbx.health);
        assertEquals("83.25.0.27", pbx.version);
        int tokenCalls = pse.tokenAttempts;
        // five minutes later: extensions only, so system information is not read again
        clock.now += 5 * 60_000L;
        poller.run(ctx);
        assertEquals("system information is hourly", tokenCalls, pse.tokenAttempts);
        clock.now += 60 * 60_000L;
        poller.run(ctx);
        assertEquals(tokenCalls + 1, pse.tokenAttempts);
    }

    @Test
    public void healthFollowsTheTrunkAndTheApi() {
        YeastarReads.Trunk t = new YeastarReads.Trunk();
        t.id = 3;
        t.name = "NetSIP 76778";
        t.type = "register";
        pse.trunks.add(t);
        pse.trunkStatus = 1;
        poller.run(ctx);
        assertEquals("ok", pbx.health);
        pse.trunkStatus = 41;
        clock.now += 15 * 60_000L;
        poller.run(ctx);
        assertEquals("degraded", pbx.health);
        assertTrue(alerts.transitions.toString(), alerts.transitions.get(alerts.transitions.size() - 1).contains("FAULT"));
        pse.trunkStatus = 1;
        clock.now += 15 * 60_000L;
        poller.run(ctx);
        assertEquals("ok", pbx.health);
        assertTrue(history.all(), history.all().contains("Health degraded to ok"));
    }

    @Test
    public void threeFailuresInARowMeanDownAndOneSuccessRecovers() {
        poller.run(ctx);
        assertEquals("ok", pbx.health);
        pse.readFailure = new YeastarException("PBX answered 500");
        poller.run(ctx);
        poller.run(ctx);
        assertEquals("two failures do not change the health", "ok", pbx.health);
        poller.run(ctx);
        assertEquals("down", pbx.health);
        pse.readFailure = null;
        clock.now += 5 * 60_000L;
        poller.run(ctx);
        assertEquals("ok", pbx.health);
    }

    @Test
    public void theHealthRuleItself() {
        assertEquals("down", PbxPoller.health("ok", 3, false, 0, 0));
        assertEquals("ok", PbxPoller.health("ok", 2, false, 0, 0));
        assertEquals("degraded", PbxPoller.health("ok", 0, true, 0, 0));
        assertEquals("degraded", PbxPoller.health("ok", 0, false, 4, 3));
        assertEquals("ok", PbxPoller.health("ok", 0, false, 4, 2));
        assertEquals("ok", PbxPoller.health("unknown", 0, false, 0, 0));
        List<String> none = history.rows;
        assertTrue(none.isEmpty());
        assertEquals(Instant.ofEpochMilli(clock.now), clock.instant());
    }
}
