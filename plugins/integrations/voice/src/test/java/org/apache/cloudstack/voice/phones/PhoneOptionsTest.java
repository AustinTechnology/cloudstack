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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.Duration;

import org.apache.cloudstack.voice.phones.PhoneTestSupport.FakePbx;
import org.apache.cloudstack.voice.phones.PhoneTestSupport.MutableClock;
import org.junit.Test;

/** The deskphone form options of one PBX: parsing into choices, phone counts per extension, the per-PBX cache, and no provisioning URL anywhere. */
public class PhoneOptionsTest {
    private final FakePbx pbx = new FakePbx().ext("201", 1).ext("202", 2).ext("203", 3)
            .phone(8, "805EC0112233", "SIP-T46U", "201", "Registered").phone(9, "805EC0112244", "CP920", "201", "Unregistered").phone(10, "805EC0112255", "SIP-T31P", null, "Unregistered");
    private final MutableClock clock = new MutableClock();
    private final PhoneOptions options = new PhoneOptions(id -> pbx.api(), clock);

    private long calls(String endpoint) {
        return pbx.allCalls.stream().filter(endpoint::equals).count();
    }

    @Test
    public void modelsExtensionsAndPhoneCounts() {
        PhoneOptions.Result r = options.read(7, null);
        assertEquals(2, r.models.size());
        assertEquals("Deskphone", r.models.get(0).type);
        assertNull("no model asked for: no methods or templates", r.methods);
        assertEquals(3, r.extensions.size());
        PhoneOptions.Ext e201 = r.extensions.get(0);
        assertEquals("201", e201.number);
        assertEquals("Ext 201", e201.name);
        assertEquals("two phones already on 201 (several are allowed, the form warns)", 2, e201.phones);
        assertEquals(java.util.List.of("SIP-T46U", "CP920"), e201.phoneModels);
        assertEquals(0, r.extensions.get(1).phones);
    }

    @Test
    public void methodsAndTemplatesForAModelCarryNoProvisioningUrl() {
        PhoneOptions.Result r = options.read(7, "sip-t46u");
        assertEquals("the PBX's spelling", "SIP-T46U", r.model);
        assertEquals(java.util.List.of("pnp", "dhcp", "rps", "rps_fqdn"), r.methods);
        assertEquals("YSDP_YealinkT4", r.templates.get(0).name);
        assertEquals("9", r.templates.get(0).id);
        StringBuilder all = new StringBuilder(r.methods.toString());
        r.templates.forEach(t -> all.append(t.name).append(t.id));
        r.models.forEach(m -> all.append(m.value));
        assertFalse(all.toString(), all.toString().contains("SECRETTOKEN") || all.toString().contains("autoprovision"));
    }

    @Test
    public void aModelWithoutRpsShowsWhatItOffers() {
        pbx.methods = java.util.List.of("pnp", "dhcp");
        assertEquals(java.util.List.of("pnp", "dhcp"), options.read(7, "SIP-T31P").methods);
    }

    @Test
    public void aModelThePbxDoesNotListIsRefused() {
        try {
            options.read(7, "SIP-T99X");
            fail();
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("does not list the model SIP-T99X"));
        }
    }

    @Test
    public void readsAreCachedForFiveMinutesPerPbxAndModel() {
        options.read(7, "SIP-T46U");
        options.read(7, "SIP-T46U");
        options.read(7, null);
        assertEquals(1, calls("extension/list"));
        assertEquals(1, calls("phone/search"));
        assertEquals(3, calls("auto_provisioning/compatibility"));
        options.read(7, "SIP-T31P");
        assertEquals("a second model reads only its own methods and templates", 1, calls("extension/list"));
        options.read(8, null);
        assertEquals("another PBX has its own entry", 2, calls("extension/list"));
        clock.now = clock.now.plus(Duration.ofMinutes(6));
        options.read(7, "SIP-T46U");
        assertEquals(3, calls("extension/list"));
    }

    @Test
    public void aWriteDropsThePbxEntries() {
        options.read(7, "SIP-T46U");
        options.invalidate(7);
        options.read(7, "SIP-T46U");
        assertEquals(2, calls("extension/list"));
    }

    @Test
    public void readsNeverWrite() {
        options.read(7, "SIP-T46U");
        assertEquals(0, pbx.writeCount());
    }
}
