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
package org.apache.cloudstack.licensing.windows;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.apache.cloudstack.licensing.spi.OsClassification;
import org.junit.Test;

/** The OS class ladder of DESIGN 4.2 on the shapes RECON found: first match wins, and the source says which rule decided. */
public class OsClassLadderTest {
    private static OsClassification ladder(String override, String halo, String os, String category) {
        return WindowsOsClassProvider.ladder(override, halo, os, category);
    }

    @Test
    public void overrideBeatsEverything() {
        OsClassification c = ladder("linux", "true", "Windows Server 2022 (64-bit)", "Windows");
        assertEquals(OsClassification.LINUX, c.osClass());
        assertEquals("override", c.source());
        assertNull(c.exemptReason());
    }

    @Test
    public void haloTrueIsWindowsServerWhateverTheGuestOsSays() {
        OsClassification c = ladder(null, "true", "Other (64-bit)", null);
        assertEquals(OsClassification.WINDOWS_SERVER, c.osClass());
        assertEquals("halo_spla", c.source());
        assertEquals(OsClassification.WINDOWS_SERVER, ladder(null, " TRUE ", "Other Ubuntu (64-bit)", "Ubuntu").osClass());
    }

    @Test
    public void haloFalseExemptsAWindowsServerButChangesNothingElse() {
        OsClassification win = ladder(null, "false", "Windows Server 2019 (64-bit)", "Windows");
        assertEquals(OsClassification.WINDOWS_SERVER, win.osClass());
        assertEquals("halo_spla_false", win.source());
        assertEquals("halo.billing.spla=false", win.exemptReason());
        OsClassification linux = ladder(null, "false", "Ubuntu 22.04 LTS", "Ubuntu");
        assertEquals(OsClassification.LINUX, linux.osClass());
        assertNull(linux.exemptReason());
        // an unknown VM stays unknown: the detail does not say what it is
        OsClassification generic = ladder(null, "false", "Other (64-bit)", null);
        assertEquals(OsClassification.UNKNOWN, generic.osClass());
        assertNull(generic.exemptReason());
    }

    @Test
    public void guestOsRuleAndTheGenericAdoptionTypes() {
        assertEquals(OsClassification.WINDOWS_SERVER, ladder(null, null, "Windows Server 2022 (64-bit)", "Windows").osClass());
        assertEquals(OsClassification.WINDOWS_DESKTOP, ladder(null, null, "Windows 10 (64-bit)", "Windows").osClass());
        assertEquals(OsClassification.LINUX, ladder(null, null, "Ubuntu 22.04 LTS", "Ubuntu").osClass());
        assertEquals(OsClassification.UNKNOWN, ladder(null, null, "Other (64-bit)", "Other").osClass());
        assertEquals(OsClassification.UNKNOWN, ladder(null, "", "Other Ubuntu (64-bit)", "Ubuntu").osClass());
        assertEquals("guest_os_generic", ladder(null, null, "Other Ubuntu (64-bit)", "Ubuntu").source());
        assertEquals(OsClassification.UNKNOWN, ladder(null, null, null, null).osClass());
        assertEquals(OsClassification.OTHER, ladder(null, null, "FreeBSD 13 (64-bit)", "BSD").osClass());
    }
}
