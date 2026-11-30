// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied. See the License for the
// specific language governing permissions and limitations
// under the License.
package org.apache.cloudstack.hyperv.migration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class CandidateDetailsTest {
    private static final String GUID = "79a5362c-a466-4088-97ff-4be57fbb4fbe";

    private static Map<String, Object> disk(String path) {
        Map<String, Object> d = new HashMap<>();
        d.put("disk_id", "SCSI:0:0"); d.put("identity", "406d832f-68d5-4e75-9f1e-69c23a093eda"); d.put("size_bytes", 214748364800L);
        d.put("path", path); d.put("differencing", false); d.put("shared", false); d.put("parent_path", null);
        return d;
    }

    private static Map<String, Object> nic(String mode, Object vlan) {
        Map<String, Object> n = new HashMap<>();
        n.put("mac", "00155d64571b"); n.put("connected", true); n.put("vlan_mode", mode); n.put("vlan_id", vlan);
        return n;
    }

    private static Map<String, Object> vm(Map<String, Object> disk, Map<String, Object> nic) {
        Map<String, Object> vm = new HashMap<>();
        vm.put("vm_id", GUID); vm.put("cpu_count", 4); vm.put("memory", Map.of("startup_bytes", 8589934592L, "dynamic", true));
        vm.put("disks", List.of(disk)); vm.put("nics", List.of(nic));
        return vm;
    }

    private static CandidateResponse row() {
        CandidateResponse r = new CandidateResponse(); r.sourceGuid = GUID; r.blockers = new ArrayList<>();
        return r;
    }

    private static String refusal(Map<String, Object> vm) {
        // Every refusal below happens before any database access, so no connection is needed.
        return assertThrows(CandidateDetails.Blocked.class, () -> CandidateDetails.join(null, "src", null, row(), vm)).getMessage();
    }

    @Test
    public void labelsKeepOnlyTheFileNameInSafeCharacters() {
        assertEquals("2019 Vanilla G2.vhdx", CandidateDetails.label("C:\\ClusterStorage\\vDisk1\\Hyper-V\\PCONRDS01\\2019 Vanilla G2.vhdx"));
        assertEquals("a?b.vhdx", CandidateDetails.label("x/a;b.vhdx"));
        assertEquals(80, CandidateDetails.label("x".repeat(200)).length());
        assertEquals("00:15:5d:64:57:1b", CandidateDetails.macLabel("00155d64571b"));
    }

    @Test
    public void diskOutsideAClusterSharedVolumeNamesTheDisk() {
        String m = refusal(vm(disk("D:\\VMs\\guest\\root.vhdx"), nic("Access", 208)));
        assertTrue(m, m.startsWith("Disk root.vhdx is not on a cluster shared volume"));
    }

    @Test
    public void chainedDiskNamesTheDisk() {
        Map<String, Object> d = disk("C:\\ClusterStorage\\vDisk1\\Hyper-V\\g\\root.vhdx"); d.put("differencing", true);
        assertEquals("Disk root.vhdx is a differencing, shared or chained VHDX; only standalone disks can be migrated.", refusal(vm(d, nic("Access", 208))));
    }

    @Test
    public void nicVlanModeAndIdAreNamedPerAdapter() {
        Map<String, Object> d = disk("C:\\ClusterStorage\\vDisk1\\Hyper-V\\g\\root.vhdx");
        assertEquals("Adapter 00:15:5d:64:57:1b: VLAN mode is Trunk; only Access mode with a VLAN ID, or Untagged on the native VLAN 1, is supported.", refusal(vm(d, nic("Trunk", null))));
        assertEquals("Adapter 00:15:5d:64:57:1b has no VLAN ID.", refusal(vm(d, nic("Access", null))));
    }

    @Test
    public void csvNameIsTheFirstPathPart() {
        assertEquals("vdisk1", CandidateDetails.csvName(CandidateDetails.csvPath("C:\\ClusterStorage\\vDisk1\\Hyper-V\\g\\root.vhdx")));
    }
}
