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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The shipped seed holds the physical cores of OS-CLASSIFICATION.md 3 and RECON 3, matched by cluster or host name. */
public class HostSeedTest {
    private final HostSeed seed = new HostSeed();

    private void expect(String cluster, String host, int sockets, int cores) {
        HostSeed.Suggestion s = seed.suggest(cluster, host).orElseThrow(() -> new AssertionError("no suggestion for " + host));
        assertEquals(host, sockets, s.sockets);
        assertEquals(host, cores, s.coresPerSocket);
        assertEquals("none", s.edition);
    }

    @Test
    public void proxmoxClustersMatchByClusterName() {
        expect("P2-Cluster01", "p2-hv07", 2, 8);
        expect("p3-cluster03", "p3-hv01", 2, 20);
    }

    @Test
    public void hyperVHostsMatchByNameWithOrWithoutADomainSuffix() {
        for (String h : new String[] {"athvh08", "ATHVH09", "athvh13.corp.example", "athvh14", "athvh15"}) {
            expect("ATCLU01", h, 2, 16);
        }
        expect("ATCLU02", "ATHVH16", 2, 12);
    }

    @Test
    public void unknownHostsGetNoSuggestion() {
        assertFalse(seed.suggest("bl-lab-cluster", "lab-kvm01").isPresent());
        assertFalse(seed.suggest(null, null).isPresent());
        assertTrue(seed.suggest(null, "athvh16").isPresent());
    }
}
