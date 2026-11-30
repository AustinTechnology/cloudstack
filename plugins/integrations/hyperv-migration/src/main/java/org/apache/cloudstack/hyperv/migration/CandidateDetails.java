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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Compare complete sets: neither ordinal positions nor VM, disk or network labels are identities.
 * Every refusal names the disk or adapter and what differs, so an operator knows what to fix.
 */
final class CandidateDetails {
    /** VLAN of an Untagged Hyper-V adapter: the source switch's native LAN. */
    static final long NATIVE_VLAN = 1L;

    private CandidateDetails() { }
    /** v1 adopts and rehomes only guests on L2 networks (the adoption path matches L2 networks by VLAN). Refuse up front. */
    static final class NonL2NetworkException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        NonL2NetworkException() { super("Network is not L2"); }
    }
    /** An inventory or comparison refusal whose message is safe to show the operator (fixed text plus sanitised labels). */
    static final class Blocked extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        Blocked(String message) { super(message); }
    }
    static void require(boolean ok) { if (!ok) { throw new IllegalArgumentException("Incomplete inventory"); } }
    static void need(boolean ok, String message) { if (!ok) { throw new Blocked(message); } }
    /** Provider-supplied text is shown only as a bounded label of safe characters. */
    static String label(Object value) {
        String s = value == null ? "?" : String.valueOf(value);
        int cut = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\')); if (cut >= 0 && cut < s.length() - 1) { s = s.substring(cut + 1); }
        s = s.replaceAll("[^A-Za-z0-9 ._()-]", "?"); return s.length() > 80 ? s.substring(0, 80) : s;
    }
    static String gib(long bytes) { return String.format(Locale.ROOT, "%.1f GiB", bytes / 1073741824.0); }
    static String mac(Object value) {
        require(value instanceof String && ((String) value).matches("(?i)([0-9a-f]{12}|([0-9a-f]{2}:){5}[0-9a-f]{2})"));
        return ((String) value).replace(":", "").toLowerCase(Locale.ROOT);
    }
    static String macLabel(String key) { return key.replaceAll("(..)(?!$)", "$1:"); }
    static long positive(Object value) {
        require(value instanceof Integer || value instanceof Long); long n = ((Number) value).longValue(); require(n > 0); return n;
    }
    static long positive(Object value, String message) {
        need(value instanceof Number, message); long n = ((Number) value).longValue(); need(n > 0, message); return n;
    }
    // External adoption stores CSV volume paths as <CSV>:<relative path>. Do not guess a share for local/UNC disks.
    static String csvPath(Object raw) {
        require(raw instanceof String); String path = ((String) raw).replace('\\', '/');
        require(path.matches("(?i)C:/ClusterStorage/[A-Z0-9_.-]+/(?:[A-Z0-9 _.()-]+/)*[A-Z0-9 _.()-]+\\.vhdx"));
        String[] parts = path.substring("C:/ClusterStorage/".length()).split("/", -1);
        for (String s : parts) { require(!s.startsWith(".") && !s.endsWith(".") && !s.endsWith(" ")); }
        return (parts[0] + ":" + String.join("/", java.util.Arrays.copyOfRange(parts, 1, parts.length))).toLowerCase(Locale.ROOT);
    }
    static String csvName(String csvPath) { return csvPath.substring(0, csvPath.indexOf(':')); }

    static void join(Connection db, String source, CandidateResponse row, Object raw) throws SQLException { join(db, source, null, row, raw); }

    static void join(Connection db, String source, String clusterUuid, CandidateResponse row, Object raw) throws SQLException {
        need(raw instanceof Map, "The source engine returned no VM detail."); Map<?, ?> vm = (Map<?, ?>) raw;
        need(row.sourceGuid.equals(vm.get("vm_id")) && vm.get("memory") instanceof Map, "The source engine returned detail for a different VM.");
        row.cpu = Math.toIntExact(positive(vm.get("cpu_count"), "Hyper-V reports no valid vCPU count."));
        Map<?, ?> memory = (Map<?, ?>) vm.get("memory"); row.memoryBytes = positive(memory.get("startup_bytes"), "Hyper-V reports no valid startup memory.");
        need(vm.get("disks") instanceof List && vm.get("nics") instanceof List, "The source engine returned no disk or adapter list.");
        Map<String, Map<String,Object>> disks = new HashMap<>(), nics = new HashMap<>(); Set<String> identities = new HashSet<>(), slots = new HashSet<>();
        Map<String, String> diskNames = new HashMap<>();
        for (Object entry : (List<?>) vm.get("disks")) {
            need(entry instanceof Map, "The source engine returned a malformed disk."); Map<?, ?> disk = (Map<?, ?>) entry; String name = label(disk.get("path"));
            String slot = disk.get("disk_id") instanceof String ? (String) disk.get("disk_id") : null;
            need(slot != null && slot.matches("(IDE|SCSI):[0-9]+:[0-9]+"), "Disk " + name + ": the controller slot is not IDE or SCSI.");
            need(slots.add(slot), "Disk " + name + ": the controller slot " + slot + " is used twice.");
            String identity; try { identity = NodeCatalog.id((String) disk.get("identity")); } catch (RuntimeException e) { throw new Blocked("Disk " + name + ": the VHDX has no readable identity (disk GUID)."); }
            need(identities.add(identity), "Disk " + name + ": the VHDX identity is not unique in this VM.");
            need(Boolean.FALSE.equals(disk.get("differencing")) && Boolean.FALSE.equals(disk.get("shared")) && disk.get("parent_path") == null,
                    "Disk " + name + " is a differencing, shared or chained VHDX; only standalone disks can be migrated.");
            Map<String,Object> d = new HashMap<>(); d.put("sourceDiskId", slot); d.put("identity", identity); d.put("sizeBytes", positive(disk.get("size_bytes"), "Disk " + name + ": Hyper-V reports no size."));
            Object sourcePath = disk.get("path"); need(sourcePath instanceof String && ((String) sourcePath).matches("(?i)[A-Z]:[\\\\/][A-Z0-9 _().\\\\/-]{1,500}\\.vhdx"), "Disk " + name + ": the path is not a plain .vhdx file path.");
            d.put("path", sourcePath);
            String csv; try { csv = csvPath(sourcePath); } catch (IllegalArgumentException e) { throw new Blocked("Disk " + name + " is not on a cluster shared volume (C:\\ClusterStorage\\<volume>\\...); only CSV disks can be migrated."); }
            need(disks.put(csv, d) == null, "Disk " + name + ": another disk of this VM has the same CSV path.");
            diskNames.put(csv, name); d.put("csv", csv);
            row.disks.add(d);
        }
        need(!row.disks.isEmpty(), "Hyper-V reports no disks for this VM.");
        for (Object entry : (List<?>) vm.get("nics")) {
            need(entry instanceof Map, "The source engine returned a malformed adapter."); Map<?, ?> nic = (Map<?, ?>) entry;
            String key; try { key = mac(nic.get("mac")); } catch (IllegalArgumentException e) { throw new Blocked("A network adapter has no valid MAC address."); }
            String m = macLabel(key);
            need(Boolean.TRUE.equals(nic.get("connected")), "Adapter " + m + " is not connected to a switch.");
            boolean untagged = "Untagged".equals(nic.get("vlan_mode"));
            need(untagged || "Access".equals(nic.get("vlan_mode")), "Adapter " + m + ": VLAN mode is " + label(nic.get("vlan_mode")) + "; only Access mode with a VLAN ID, or Untagged on the native VLAN " + NATIVE_VLAN + ", is supported.");
            // Untagged on the Hyper-V switch is the native LAN, VLAN 1 (the vlan://1 CloudStack network; on vmbr2 it is tag=1,
            // carried native-untagged by the uplink). The network join below still requires the CloudStack network to be vlan://1.
            long vlan = untagged ? NATIVE_VLAN : positive(nic.get("vlan_id"), "Adapter " + m + " has no VLAN ID."); need(vlan < 4095, "Adapter " + m + ": VLAN ID " + vlan + " is out of range.");
            Map<String,Object> n = new HashMap<>(); n.put("mac", key); n.put("vlan", vlan); n.put("targetBridge", "vmbr2"); if (untagged) { n.put("untagged", true); } row.nics.add(n);
            need(nics.put(key, n) == null, "Two adapters of this VM have MAC address " + m + ".");
        }
        if (!row.inCloudStack) { sourcePools(db, source, clusterUuid, row, diskNames); return; }
        need(row.accountUuid != null && row.serviceOfferingUuid != null, "The CloudStack VM has no account or compute offering.");
        try (var q = db.prepareStatement("SELECT COALESCE(o.cpu,(SELECT d.value FROM vm_instance_details d WHERE d.vm_id=i.id AND d.name='cpuNumber')),COALESCE(o.ram_size,(SELECT d.value FROM vm_instance_details d WHERE d.vm_id=i.id AND d.name='memory')) FROM vm_instance i JOIN service_offering o ON o.id=i.service_offering_id WHERE i.uuid=?")) {
            q.setString(1,row.cloudStackVmId); try(var r=q.executeQuery()) { need(r.next(), "The CloudStack VM has no compute offering record.");
                if (r.getLong(1)!=row.cpu) { row.warnings.add("CloudStack has " + r.getLong(1) + " vCPU, Hyper-V has " + row.cpu + "."); }
                long hvMib = row.memoryBytes/1048576L;
                if (r.getLong(2)!=hvMib) {
                    row.warnings.add("CloudStack memory is " + r.getLong(2) + " MiB, Hyper-V startup memory is " + hvMib + " MiB"
                            + (Boolean.TRUE.equals(memory.get("dynamic")) ? " (dynamic memory is on; the extension sizes it from dynamic_memory_mb_per_cpu)." : "."));
                }
            }
        }
        try (var q = db.prepareStatement("SELECT v.uuid,v.path,v.size,v.pool_id,o.uuid,v.state,v.account_id=i.account_id,p.uuid,o.tags,p.name FROM volumes v JOIN vm_instance i ON i.id=v.instance_id LEFT JOIN storage_pool p ON p.id=v.pool_id AND p.removed IS NULL LEFT JOIN disk_offering o ON o.id=v.disk_offering_id AND o.removed IS NULL WHERE i.uuid=? AND v.removed IS NULL")) {
            q.setString(1,row.cloudStackVmId); try (var r=q.executeQuery()) { while (r.next()) {
                String path=r.getString(2); String vol = label(path);
                if (path==null) { row.blockers.add("A CloudStack volume has no path."); continue; }
                var d=disks.remove(path.toLowerCase(Locale.ROOT));
                if (d==null) { row.blockers.add("CloudStack volume " + vol + " matches no Hyper-V disk of this VM (CloudStack path " + label(path) + ")."); continue; }
                String name = diskNames.get((String) d.get("csv"));
                if (r.getLong(3)!=(long)d.get("sizeBytes")) { row.blockers.add("Disk " + name + ": CloudStack volume size " + gib(r.getLong(3)) + " differs from the VHDX size " + gib((long) d.get("sizeBytes")) + "."); }
                if (r.getString(5)==null) { row.blockers.add("Disk " + name + ": the CloudStack volume has no disk offering."); }
                if (!"Ready".equals(r.getString(6))) { row.blockers.add("Disk " + name + ": the CloudStack volume is " + label(r.getString(6)) + ", not Ready."); }
                if (!r.getBoolean(7)) { row.blockers.add("Disk " + name + ": the CloudStack volume belongs to a different account than the VM."); }
                if (r.getString(8)==null) { row.blockers.add("Disk " + name + ": the CloudStack volume has no storage pool."); continue; }
                d.put("sourcePoolUuid",r.getString(8)); d.put("volumeUuid", r.getString(1)); d.put("sourceOfferingUuid", r.getString(5));
                try { d.put("storageTier", TargetCatalog.sourceTier(db,r.getLong(4),r.getString(9)).name()); }
                catch (IllegalArgumentException e) { row.blockers.add("Disk " + name + " (pool " + label(r.getString(10)) + "): " + e.getMessage() + "."); }
            } }
        }
        for (var left : disks.keySet()) { row.blockers.add("Hyper-V disk " + diskNames.get(left) + " has no CloudStack volume."); }
        try (var q=db.prepareStatement("SELECT n.uuid,n.mac_address,n.ip4_address,n.broadcast_uri,g.uuid,g.broadcast_uri,g.guest_type FROM nics n JOIN vm_instance v ON v.id=n.instance_id LEFT JOIN networks g ON g.id=n.network_id AND g.removed IS NULL WHERE v.uuid=? AND n.removed IS NULL")) {
            q.setString(1,row.cloudStackVmId); try(var r=q.executeQuery()) { while(r.next()) {
                String csMac; try { csMac = mac(r.getString(2)); } catch (IllegalArgumentException e) { row.blockers.add("A CloudStack NIC has no valid MAC address."); continue; }
                String m = macLabel(csMac); var n=nics.remove(csMac);
                if (n==null) { row.blockers.add("CloudStack NIC " + m + " is not an adapter of the Hyper-V VM (Hyper-V adapters: " + String.join(", ", macsOf(row)) + ")."); continue; }
                if (r.getString(5)==null) { row.blockers.add("CloudStack NIC " + m + " is not attached to a network."); continue; }
                if (!"L2".equalsIgnoreCase(r.getString(7))) { throw new NonL2NetworkException(); }
                String vlan="vlan://" + n.get("vlan");
                if (!vlan.equals(r.getString(6))) { row.blockers.add("NIC " + m + ": Hyper-V VLAN is " + n.get("vlan") + (Boolean.TRUE.equals(n.get("untagged")) ? " (Untagged = native VLAN)" : "") + " but the CloudStack network is " + label(r.getString(6)) + "."); }
                else if (r.getString(4)!=null && !vlan.equals(r.getString(4))) { row.blockers.add("NIC " + m + ": the CloudStack NIC isolation URI " + label(r.getString(4)) + " differs from VLAN " + n.get("vlan") + "."); }
                n.put("nicUuid",r.getString(1)); n.put("networkUuid",r.getString(5)); n.put("ip",r.getString(3));
            } }
        }
        for (String left : new TreeSet<>(nics.keySet())) { row.blockers.add("Hyper-V adapter " + macLabel(left) + " has no CloudStack NIC."); }
    }

    private static List<String> macsOf(CandidateResponse row) {
        List<String> out = new ArrayList<>(); for (var n : row.nics) { out.add(macLabel((String) n.get("mac"))); } return out;
    }

    /**
     * Source pool of an unmanaged VM's disks. Either an explicit server-side binding, or the External pool registered for the
     * disk's CSV in the saved source's cluster (its externalBacking ends in the CSV name and it is attached to that cluster).
     */
    private static void sourcePools(Connection db, String source, String clusterUuid, CandidateResponse row, Map<String, String> diskNames) throws SQLException {
        for (var d : row.disks) {
            String name = diskNames.get((String) d.get("csv")); Long pool = null;
            try (var q = db.prepareStatement("SELECT p.id FROM hvmig_source_disk_pool b JOIN storage_pool p ON p.uuid=b.pool_uuid AND p.removed IS NULL WHERE b.source_uuid=? AND b.vm_guid=? AND b.vhd_guid=?")) {
                q.setString(1, source); q.setString(2, row.sourceGuid); q.setString(3, (String) d.get("identity"));
                try (var r = q.executeQuery()) { if (r.next()) { pool = r.getLong(1); } }
            }
            if (pool == null && clusterUuid != null) {
                try (var q = db.prepareStatement("SELECT p.id FROM storage_pool p JOIN storage_pool_details c ON c.pool_id=p.id AND c.name=? JOIN storage_pool_details b ON b.pool_id=p.id AND b.name='externalBacking' WHERE p.removed IS NULL AND LOWER(b.value) LIKE ?")) {
                    q.setString(1, "externalCluster." + clusterUuid); q.setString(2, "csv/@%/" + ((String) d.get("csv")).substring(0, ((String) d.get("csv")).indexOf(':')).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"));
                    try (var r = q.executeQuery()) {
                        if (r.next()) { pool = r.getLong(1); }
                        if (pool != null && r.next()) { throw new Blocked("Disk " + name + ": more than one CloudStack storage pool is registered for CSV " + csvName((String) d.get("csv")) + "."); }
                    }
                }
            }
            if (pool == null) { throw new Blocked("Disk " + name + ": no CloudStack External storage pool is registered for CSV " + csvName((String) d.get("csv")) + " of this source cluster."); }
            try { d.put("storageTier", TargetCatalog.poolTier(db, pool).name()); }
            catch (IllegalArgumentException e) { throw new Blocked("Disk " + name + " (CSV " + csvName((String) d.get("csv")) + "): " + e.getMessage() + "."); }
        }
    }
}
