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
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Compare complete sets: neither ordinal positions nor VM, disk or network labels are identities. */
final class CandidateDetails {
    private CandidateDetails() { }
    /** v1 adopts and rehomes only guests on L2 networks (the adoption path matches L2 networks by VLAN). Refuse up front. */
    static final class NonL2NetworkException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        NonL2NetworkException() { super("Network is not L2"); }
    }
    static void require(boolean ok) { if (!ok) { throw new IllegalArgumentException("Incomplete inventory"); } }
    static String mac(Object value) {
        require(value instanceof String && ((String) value).matches("(?i)([0-9a-f]{12}|([0-9a-f]{2}:){5}[0-9a-f]{2})"));
        return ((String) value).replace(":", "").toLowerCase(Locale.ROOT);
    }
    static long positive(Object value) {
        require(value instanceof Integer || value instanceof Long); long n = ((Number) value).longValue(); require(n > 0); return n;
    }
    // External adoption stores CSV volume paths as <CSV>:<relative path>. Do not guess a share for local/UNC disks.
    static String csvPath(Object raw) {
        require(raw instanceof String); String path = ((String) raw).replace('\\', '/');
        require(path.matches("(?i)C:/ClusterStorage/[A-Z0-9_.-]+/(?:[A-Z0-9 _.()-]+/)*[A-Z0-9 _.()-]+\\.vhdx"));
        String[] parts = path.substring("C:/ClusterStorage/".length()).split("/", -1);
        for (String s : parts) { require(!s.startsWith(".") && !s.endsWith(".") && !s.endsWith(" ")); }
        return (parts[0] + ":" + String.join("/", java.util.Arrays.copyOfRange(parts, 1, parts.length))).toLowerCase(Locale.ROOT);
    }
    static void join(Connection db, String source, CandidateResponse row, Object raw) throws SQLException {
        require(raw instanceof Map); Map<?, ?> vm = (Map<?, ?>) raw;
        require(row.sourceGuid.equals(vm.get("vm_id")) && vm.get("memory") instanceof Map);
        row.cpu = Math.toIntExact(positive(vm.get("cpu_count"))); row.memoryBytes = positive(((Map<?, ?>) vm.get("memory")).get("startup_bytes"));
        require(vm.get("disks") instanceof List && vm.get("nics") instanceof List);
        Map<String, Map<String,Object>> disks = new HashMap<>(), nics = new HashMap<>(); Set<String> identities = new HashSet<>(), slots = new HashSet<>();
        for (Object entry : (List<?>) vm.get("disks")) {
            require(entry instanceof Map); Map<?, ?> disk = (Map<?, ?>) entry;
            String slot = (String) disk.get("disk_id"), identity = NodeCatalog.id((String) disk.get("identity"));
            require(slot != null && slot.matches("(IDE|SCSI):[0-9]+:[0-9]+") && slots.add(slot) && identities.add(identity));
            require(Boolean.FALSE.equals(disk.get("differencing")) && Boolean.FALSE.equals(disk.get("shared")) && disk.get("parent_path") == null);
            Map<String,Object> d = new HashMap<>(); d.put("sourceDiskId", slot); d.put("identity", identity); d.put("sizeBytes", positive(disk.get("size_bytes")));
            Object sourcePath=disk.get("path"); require(sourcePath instanceof String && ((String)sourcePath).matches("(?i)[A-Z]:[\\\\/][A-Z0-9 _().\\\\/-]{1,500}\\.vhdx"));
            d.put("path",sourcePath);
            row.disks.add(d); if (row.inCloudStack) { require(disks.put(csvPath(disk.get("path")), d) == null); }
        }
        require(!row.disks.isEmpty());
        for (Object entry : (List<?>) vm.get("nics")) {
            require(entry instanceof Map); Map<?, ?> nic = (Map<?, ?>) entry; String key = mac(nic.get("mac"));
            require("Access".equals(nic.get("vlan_mode")) && Boolean.TRUE.equals(nic.get("connected")));
            long vlan = positive(nic.get("vlan_id")); require(vlan < 4095);
            Map<String,Object> n = new HashMap<>(); n.put("mac", key); n.put("vlan", vlan); n.put("targetBridge", "vmbr2"); row.nics.add(n); require(nics.put(key,n) == null);
        }
        if (!row.inCloudStack) {
            for (var d : row.disks) {
                try (var q = db.prepareStatement("SELECT p.id FROM hvmig_source_disk_pool b JOIN storage_pool p ON p.uuid=b.pool_uuid AND p.removed IS NULL WHERE b.source_uuid=? AND b.vm_guid=? AND b.vhd_guid=?")) {
                    q.setString(1, source); q.setString(2, row.sourceGuid); q.setString(3, (String) d.get("identity"));
                    try (var r=q.executeQuery()) { require(r.next()); d.put("storageTier", TargetCatalog.poolTier(db,r.getLong(1)).name()); }
                }
            }
            return;
        }
        require(row.accountUuid != null && row.serviceOfferingUuid != null);
        try (var q = db.prepareStatement("SELECT COALESCE(o.cpu,(SELECT d.value FROM vm_instance_details d WHERE d.vm_id=i.id AND d.name='cpuNumber')),COALESCE(o.ram_size,(SELECT d.value FROM vm_instance_details d WHERE d.vm_id=i.id AND d.name='memory')) FROM vm_instance i JOIN service_offering o ON o.id=i.service_offering_id WHERE i.uuid=?")) {
            q.setString(1,row.cloudStackVmId); try(var r=q.executeQuery()) { require(r.next());
                if (r.getLong(1)!=row.cpu) { row.warnings.add("CloudStack's CPU count differs from Hyper-V."); }
                if (r.getLong(2)!=row.memoryBytes/1048576L) { row.warnings.add("CloudStack's memory differs from Hyper-V startup memory."); }
            }
        }
        try (var q = db.prepareStatement("SELECT v.uuid,v.path,v.size,v.pool_id,o.uuid,v.state,v.account_id=i.account_id,p.uuid,o.tags FROM volumes v JOIN vm_instance i ON i.id=v.instance_id LEFT JOIN storage_pool p ON p.id=v.pool_id AND p.removed IS NULL LEFT JOIN disk_offering o ON o.id=v.disk_offering_id AND o.removed IS NULL WHERE i.uuid=? AND v.removed IS NULL")) {
            q.setString(1,row.cloudStackVmId); try (var r=q.executeQuery()) { while (r.next()) {
                String path=r.getString(2); require(path!=null); var d=disks.remove(path.toLowerCase(Locale.ROOT));
                require(d!=null && r.getLong(3)==(long)d.get("sizeBytes") && r.getString(5)!=null && "Ready".equals(r.getString(6)) && r.getBoolean(7));
                require(r.getString(8)!=null); d.put("sourcePoolUuid",r.getString(8)); d.put("volumeUuid", r.getString(1)); d.put("sourceOfferingUuid", r.getString(5)); d.put("storageTier", TargetCatalog.sourceTier(db,r.getLong(4),r.getString(9)).name());
            } }
        }
        require(disks.isEmpty());
        try (var q=db.prepareStatement("SELECT n.uuid,n.mac_address,n.ip4_address,n.broadcast_uri,g.uuid,g.broadcast_uri,g.guest_type FROM nics n JOIN vm_instance v ON v.id=n.instance_id LEFT JOIN networks g ON g.id=n.network_id AND g.removed IS NULL WHERE v.uuid=? AND n.removed IS NULL")) {
            q.setString(1,row.cloudStackVmId); try(var r=q.executeQuery()) { while(r.next()) {
                var n=nics.remove(mac(r.getString(2))); require(n!=null && r.getString(5)!=null);
                if (!"L2".equalsIgnoreCase(r.getString(7))) { throw new NonL2NetworkException(); }
                String vlan="vlan://" + n.get("vlan"); require(vlan.equals(r.getString(6)) && (r.getString(4)==null || vlan.equals(r.getString(4))));
                n.put("nicUuid",r.getString(1)); n.put("networkUuid",r.getString(5)); n.put("ip",r.getString(3));
            } }
        }
        require(nics.isEmpty());
    }
}
