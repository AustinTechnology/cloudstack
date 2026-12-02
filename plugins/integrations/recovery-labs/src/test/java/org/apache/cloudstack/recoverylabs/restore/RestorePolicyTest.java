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
package org.apache.cloudstack.recoverylabs.restore;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.junit.Test;

import com.cloud.utils.exception.CloudRuntimeException;

public class RestorePolicyTest {
    private static final Instant NOW = Instant.parse("2026-12-02T04:00:00Z");

    private static List<VbrRestClient.RestorePoint> points() {
        List<VbrRestClient.RestorePoint> l = new ArrayList<>();
        l.add(FakeVeeam.point("old", "2026-11-25T16:03:00+08:00"));
        l.add(FakeVeeam.point("new", "2026-12-02T10:00:00+08:00"));
        l.add(FakeVeeam.point("mid", "2026-11-30T22:00:00.123+08:00"));
        l.add(FakeVeeam.point("nodate", null));
        return l;
    }

    @Test
    public void latestIsTheNewestWhateverTheOrderOrOffset() {
        RestorePointRef r = RestorePolicy.pick(points(), "latest", "bo", NOW);
        assertEquals("new", r.id);
        assertEquals(Instant.parse("2026-12-02T02:00:00Z"), r.time);
        assertEquals("bo", r.backupObjectId);
        assertEquals("a blank policy means latest", "new", RestorePolicy.pick(points(), "", "bo", NOW).id);
        assertEquals("new", RestorePolicy.pick(points(), null, "bo", NOW).id);
    }

    @Test
    public void latestOlderThanSkipsTheFreshPoints() {
        assertEquals("new is 2 h old, so 24 h back gives mid", "mid", RestorePolicy.pick(points(), "latest_older_than:24", "bo", NOW).id);
        assertEquals("old", RestorePolicy.pick(points(), "latest_older_than:120", "bo", NOW).id);
        assertNull(RestorePolicy.pick(points(), "latest_older_than:2400", "bo", NOW));
    }

    @Test
    public void fixedPicksThatPointOrNothing() {
        assertEquals("mid", RestorePolicy.pick(points(), "fixed:mid", "bo", NOW).id);
        assertNull(RestorePolicy.pick(points(), "fixed:gone", "bo", NOW));
    }

    @Test
    public void anUnknownPolicyIsAnErrorNotALatest() {
        for (String p : new String[] {"yesterday", "latest_older_than:soon"}) {
            try {
                RestorePolicy.pick(points(), p, "bo", NOW);
                fail(p);
            } catch (CloudRuntimeException e) {
                // expected
            }
        }
        assertNull(RestorePolicy.pick(new ArrayList<>(), "latest", "bo", NOW));
    }
}
