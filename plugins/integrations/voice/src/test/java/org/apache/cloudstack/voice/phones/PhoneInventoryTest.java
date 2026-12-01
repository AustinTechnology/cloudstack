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
package org.apache.cloudstack.voice.phones;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.Duration;

import org.apache.cloudstack.voice.phones.PhoneTestSupport.FakePbx;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.MemStore;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.MutableClock;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.RecHistory;
import org.junit.Before;
import org.junit.Test;

/** The inventory poll: upsert by MAC, History on transitions, Missing after two polls, Removed after seven days, and no change when a poll fails. */
public class PhoneInventoryTest {
    private FakePbx pbx;
    private MemStore store;
    private RecHistory history;
    private MutableClock clock;
    private PhoneInventory inv;

    @Before
    public void setUp() {
        pbx = new FakePbx().phone(7, "80:5E:C0:11:22:33", "SIP-T46U", "201", "Unregistered").phone(8, "805EC0AABBCC", "SIP-T46U", null, "Unregistered");
        store = new MemStore();
        history = new RecHistory();
        clock = new MutableClock();
        inv = new PhoneInventory(store, history, clock);
    }

    @Test
    public void aFirstPollInsertsEveryPhoneOnceWithItsProvisioningMethod() {
        inv.reconcile(1, pbx.api());
        inv.reconcile(1, pbx.api());
        assertEquals(2, store.rows.size());
        PhoneRow p = store.byMac("805EC0112233");
        assertEquals("201", p.extNumber);
        assertEquals("rps", p.method);
        assertEquals(Long.valueOf(7), p.pbxPhoneId);
        assertEquals(PhoneRow.ACTIVE, p.state);
        assertEquals("one Discovered event per phone, none for repeats", 2, history.events.stream().filter(e -> e.startsWith(PhoneInventory.EVENT_DISCOVERED)).count());
        assertNull(store.byMac("805EC0AABBCC").extNumber);
    }

    @Test
    public void aRegistrationChangeIsRecordedInHistory() {
        inv.reconcile(1, pbx.api());
        pbx.phones.get(0).put("assigned_ext_status", "Registered");
        inv.reconcile(1, pbx.api());
        assertTrue(history.events.toString(), history.events.stream().anyMatch(e -> e.startsWith(PhoneInventory.EVENT_STATUS) && e.contains("Unregistered -> Registered")));
        assertEquals("Registered", store.byMac("805EC0112233").regStatus);
    }

    @Test
    public void aPhoneMissingFromTwoPollsBecomesMissingThenRemovedAfterSevenDaysAndComesBack() {
        inv.reconcile(1, pbx.api());
        pbx.phones.remove(1);
        inv.reconcile(1, pbx.api());
        assertEquals("one miss is not enough", PhoneRow.ACTIVE, store.byMac("805EC0AABBCC").state);
        inv.reconcile(1, pbx.api());
        assertEquals(PhoneRow.MISSING, store.byMac("805EC0AABBCC").state);
        assertEquals(PhoneRow.ACTIVE, store.byMac("805EC0112233").state);
        clock.now = clock.now.plus(Duration.ofDays(8));
        inv.reconcile(1, pbx.api());
        PhoneRow gone = store.byMac("805EC0AABBCC");
        assertEquals(PhoneRow.REMOVED, gone.state);
        assertNotNull(gone.removed);
        pbx.phone(9, "805EC0AABBCC", "SIP-T46U", "202", "Registered");
        inv.reconcile(1, pbx.api());
        PhoneRow back = store.byMac("805EC0AABBCC");
        assertEquals(PhoneRow.ACTIVE, back.state);
        assertNull(back.removed);
        assertEquals("the row is reused, so its History stays attached", gone.uuid, back.uuid);
    }

    @Test
    public void aFailedPollChangesNothing() {
        inv.reconcile(1, pbx.api());
        pbx.failing.add("phone/search");
        try {
            inv.reconcile(1, pbx.api());
            fail();
        } catch (RuntimeException e) {
            // the scheduler counts the failure
        }
        pbx.failing.clear();
        assertEquals(0, store.byMac("805EC0112233").missedPolls);
        assertEquals(PhoneRow.ACTIVE, store.byMac("805EC0AABBCC").state);
    }

    @Test
    public void aPhoneSeenOnAnotherPbxIsReassignedAndRecorded() {
        inv.reconcile(1, pbx.api());
        FakePbx other = new FakePbx().phone(3, "80:5E:C0:11:22:33", "SIP-T46U", "301", "Registered");
        inv.reconcile(2, other.api());
        assertEquals(Long.valueOf(2), store.byMac("805EC0112233").pbxId);
        assertTrue(history.has(PhoneInventory.EVENT_PBX));
    }
}
