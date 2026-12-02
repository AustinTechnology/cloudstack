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
package org.apache.cloudstack.licensing.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.apache.cloudstack.licensing.spi.DefaultOsClassProvider;
import org.apache.cloudstack.licensing.spi.OsClassification;
import org.junit.Test;

public class LaddersTest {

    @Test
    public void coreCountLadder() {
        assertEquals(Integer.valueOf(6), VcpuLadder.resolve(2, "6", "{\"cpus\":4}").vcpu);
        assertEquals(VcpuLadder.DETAIL, VcpuLadder.resolve(2, "6", null).source);
        assertEquals(Integer.valueOf(2), VcpuLadder.resolve(2, null, "{\"cpus\":4}").vcpu);
        assertEquals(VcpuLadder.OFFERING, VcpuLadder.resolve(2, " ", null).source);
        assertEquals(Integer.valueOf(4), VcpuLadder.resolve(null, null, "{\"cpus\":4}").vcpu);
        assertEquals(VcpuLadder.MANIFEST, VcpuLadder.resolve(null, "0", "{\"cpus\":\"4\"}").source);
        assertNull(VcpuLadder.resolve(null, null, "not json").vcpu);
        assertEquals(VcpuLadder.UNKNOWN, VcpuLadder.resolve(null, null, null).source);
    }

    private static String cls(String name, String category) {
        return DefaultOsClassProvider.classifyGuestOs(name, category).osClass();
    }

    @Test
    public void guestOsRule() {
        assertEquals(OsClassification.WINDOWS_SERVER, cls("Windows Server 2022 (64-bit)", "Windows"));
        assertEquals(OsClassification.WINDOWS_DESKTOP, cls("Windows 11 (64-bit)", "Windows"));
        assertEquals(OsClassification.WINDOWS_DESKTOP, cls("Windows 10 (32-bit)", "Windows"));
        assertEquals(OsClassification.LINUX, cls("Ubuntu 22.04 LTS", "Ubuntu"));
        assertEquals(OsClassification.LINUX, cls("CentOS 7", "CentOS"));
        // the generic adoption types prove nothing, even though the Proxmox one sits in the Ubuntu category
        assertEquals(OsClassification.UNKNOWN, cls("Other Ubuntu (64-bit)", "Ubuntu"));
        assertEquals(OsClassification.UNKNOWN, cls("Other (64-bit)", "Other"));
        assertEquals(OsClassification.OTHER, cls("FreeBSD 13", "Other"));
        assertEquals(OsClassification.UNKNOWN, cls(null, null));
    }
}
