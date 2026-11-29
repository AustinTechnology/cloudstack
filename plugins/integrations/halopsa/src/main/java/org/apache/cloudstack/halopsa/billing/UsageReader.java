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
package org.apache.cloudstack.halopsa.billing;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import org.apache.cloudstack.halopsa.billing.engine.Sku;
import org.apache.cloudstack.halopsa.billing.engine.UsageRow;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;

import com.cloud.utils.db.TransactionLegacy;
import com.cloud.utils.exception.CloudRuntimeException;

/**
 * Reads one GMT usage day from the usage server's {@code cloud_usage} table (the rows {@code listUsageRecords} returns, hidden rows left out) and
 * translates the numeric ids to uuids with the {@code cloud} tables. One instance serves one run: lookups are cached across days.
 * The usage database is read through its own connection ({@code TransactionLegacy.USAGE_DB}), as the usage DAOs do.
 */
public class UsageReader {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final int CHUNK = 500;

    private final Set<Integer> types = new HashSet<>();
    private final Map<Long, String[]> vms = new HashMap<>();
    private final Map<Long, Object[]> vmOs = new HashMap<>();
    private final Map<Long, String> domains = new HashMap<>();
    private final Map<Long, String> offerings = new HashMap<>();
    private final Map<Long, Long[]> offeringCpuRam = new HashMap<>();
    private final Map<Long, String> projectsByAccount = new HashMap<>();
    private final Map<String, String[]> others = new HashMap<>();
    private final Map<Long, Boolean> templateWindows = new HashMap<>();
    private final Map<Long, Boolean> splaOverrides = new HashMap<>();
    private boolean staticLoaded;

    public UsageReader(List<Sku> skus) {
        for (Sku s : skus) {
            for (int t : typesOf(s.getSource())) {
                types.add(t);
            }
        }
    }

    static int[] typesOf(Sku.Source s) {
        switch (s) {
            case VCPU:
            case RAM_GB:
            case SPLA_VCPU:
            case VM_COUNT:
                return new int[] {UsageRow.RUNNING_VM, UsageRow.ALLOCATED_VM};
            case VOLUME_GB:
                return new int[] {UsageRow.VOLUME};
            case PUBLIC_IP:
                return new int[] {UsageRow.IP_ADDRESS};
            case VPC:
                return new int[] {UsageRow.VPC};
            case BACKUP_GB:
                return new int[] {UsageRow.BACKUP};
            case VM_SNAPSHOT_GB:
                return new int[] {UsageRow.VM_SNAPSHOT, UsageRow.VM_SNAPSHOT_ON_PRIMARY};
            case VOLUME_SNAPSHOT_GB:
                return new int[] {UsageRow.SNAPSHOT};
            case BANDWIDTH_GB:
                return new int[] {UsageRow.NETWORK_BYTES_SENT, UsageRow.NETWORK_BYTES_RECEIVED};
            default:
                return new int[0];
        }
    }

    private static class Raw {
        int type;
        double hours;
        Long vmId;
        String vmName;
        Long cpu;
        Long memory;
        Long offeringId;
        Long templateId;
        Long usageId;
        String kind;
        Long size;
        Instant start;
        long accountId;
        long domainId;
    }

    /** The usage server's last successful job end ({@code lastsuccessfuljob} of {@code listUsageServerMetrics}), or {@code null} when none ran. */
    public static Instant lastSuccessfulJob() {
        return usage(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT end_millis FROM usage_job WHERE end_millis > 0 AND success = 1 ORDER BY end_millis DESC LIMIT 1");
                    ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Instant.ofEpochMilli(rs.getLong(1)) : null;
            }
        });
    }

    private interface UsageBody<T> {
        T run(Connection c) throws SQLException;
    }

    /**
     * A standalone connection to the usage database. {@code TransactionLegacy.open(USAGE_DB)} would switch the thread's current transaction to the
     * usage database and leave it there, so the next DAO call of the billing thread (a domain lookup in the mapping service) would read the wrong schema.
     */
    private static <T> T usage(UsageBody<T> body) {
        try (Connection c = TransactionLegacy.getStandaloneUsageConnection()) {
            if (c == null) {
                throw new CloudRuntimeException("Usage database: no connection available");
            }
            return body.run(c);
        } catch (SQLException e) {
            throw new CloudRuntimeException("Usage database: " + e.getMessage(), e);
        }
    }

    /** The rows of one GMT usage day. Refuses a record that does not start at 00:00 GMT: the day assignment would be wrong. */
    public List<UsageRow> readDay(LocalDate day) {
        loadStatic();
        Instant from = day.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant to = day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        List<Raw> raws = usage(c -> {
            StringBuilder in = new StringBuilder();
            for (int t : types) {
                in.append(in.length() == 0 ? "" : ",").append(t);
            }
            List<Raw> out = new ArrayList<>();
            if (in.length() == 0) {
                return out;
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT usage_type, raw_usage, vm_instance_id, vm_name, cpu_cores, memory, offering_id, template_id, usage_id, `type`, size, "
                    + "start_date, account_id, domain_id FROM cloud_usage WHERE is_hidden = 0 AND start_date >= ? AND start_date < ? AND usage_type IN (" + in + ")")) {
                ps.setTimestamp(1, Timestamp.from(from), java.util.Calendar.getInstance(UTC));
                ps.setTimestamp(2, Timestamp.from(to), java.util.Calendar.getInstance(UTC));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Raw r = new Raw();
                        r.type = rs.getInt(1);
                        r.hours = rs.getDouble(2);
                        r.vmId = lng(rs, 3);
                        r.vmName = rs.getString(4);
                        r.cpu = lng(rs, 5);
                        r.memory = lng(rs, 6);
                        r.offeringId = lng(rs, 7);
                        r.templateId = lng(rs, 8);
                        r.usageId = lng(rs, 9);
                        r.kind = rs.getString(10);
                        r.size = lng(rs, 11);
                        Timestamp ts = rs.getTimestamp(12, Calendar.getInstance(UTC));
                        r.start = ts.toInstant();
                        r.accountId = rs.getLong(13);
                        r.domainId = rs.getLong(14);
                        out.add(r);
                    }
                }
            }
            return out;
        });
        for (Raw r : raws) {
            if (r.start.getEpochSecond() % 86400 != 0) {
                throw new CloudRuntimeException("Usage record starting " + r.start + " is not aligned to a GMT day: check usage.aggregation.timezone (must be GMT) and the database time zone");
            }
        }
        resolveIds(raws);
        List<UsageRow> out = new ArrayList<>();
        for (Raw r : raws) {
            out.add(toRow(r));
        }
        return out;
    }

    private static Long lng(ResultSet rs, int i) throws SQLException {
        long v = rs.getLong(i);
        return rs.wasNull() ? null : v;
    }

    private void loadStatic() {
        if (staticLoaded) {
            return;
        }
        for (Row r : HaloDb.query("SELECT id, uuid FROM cloud.domain")) {
            domains.put(r.lng("id"), r.str("uuid"));
        }
        for (Row r : HaloDb.query("SELECT id, uuid FROM cloud.disk_offering")) {
            offerings.put(r.lng("id"), r.str("uuid"));
        }
        for (Row r : HaloDb.query("SELECT id, cpu, ram_size FROM cloud.service_offering WHERE cpu IS NOT NULL AND ram_size IS NOT NULL")) {
            offeringCpuRam.put(r.lng("id"), new Long[] {r.lng("cpu"), r.lng("ram_size")});
        }
        for (Row r : HaloDb.query("SELECT project_account_id, uuid FROM cloud.projects WHERE removed IS NULL")) {
            projectsByAccount.put(r.lng("project_account_id"), r.str("uuid"));
        }
        staticLoaded = true;
    }

    private static String inList(Set<Long> ids) {
        StringBuilder b = new StringBuilder();
        for (Long id : ids) {
            b.append(b.length() == 0 ? "" : ",").append(id.longValue());
        }
        return b.toString();
    }

    private static List<Set<Long>> chunks(Set<Long> ids) {
        List<Set<Long>> out = new ArrayList<>();
        Set<Long> cur = new HashSet<>();
        for (Long id : ids) {
            cur.add(id);
            if (cur.size() >= CHUNK) {
                out.add(cur);
                cur = new HashSet<>();
            }
        }
        if (!cur.isEmpty()) {
            out.add(cur);
        }
        return out;
    }

    private void resolveIds(List<Raw> raws) {
        Set<Long> vmIds = new HashSet<>();
        Set<Long> tplIds = new HashSet<>();
        Set<Long> volIds = new HashSet<>();
        Set<Long> ipIds = new HashSet<>();
        Set<Long> vpcIds = new HashSet<>();
        for (Raw r : raws) {
            if (r.vmId != null && !vms.containsKey(r.vmId)) {
                vmIds.add(r.vmId);
            }
            if (r.templateId != null && !templateWindows.containsKey(r.templateId)) {
                tplIds.add(r.templateId);
            }
            if (r.vmId == null && r.usageId != null) {
                (r.type == UsageRow.VOLUME ? volIds : r.type == UsageRow.IP_ADDRESS ? ipIds : r.type == UsageRow.VPC ? vpcIds : new HashSet<Long>()).add(r.usageId);
            }
        }
        for (Set<Long> c : chunks(vmIds)) {
            for (Row r : HaloDb.query("SELECT v.id, v.uuid, v.instance_name, v.display_name, v.guest_os_id, v.`type` AS vm_type FROM cloud.vm_instance v WHERE v.id IN (" + inList(c) + ")")) {
                vms.put(r.lng("id"), new String[] {r.str("uuid"), r.str("display_name") != null ? r.str("display_name") : r.str("instance_name"), r.str("vm_type")});
                vmOs.put(r.lng("id"), new Object[] {r.lng("guest_os_id")});
            }
            for (Row r : HaloDb.query("SELECT vm_id, `value` FROM cloud.vm_instance_details WHERE name = 'halo.billing.spla' AND vm_id IN (" + inList(c) + ")")) {
                splaOverrides.put(r.lng("vm_id"), "true".equalsIgnoreCase(r.str("value")));
            }
        }
        Set<Long> osIds = new HashSet<>();
        for (Object[] o : vmOs.values()) {
            if (o[0] != null && !templateWindows.containsKey(-((Long) o[0]))) {
                osIds.add((Long) o[0]);
            }
        }
        // guest os id -> windows: stored in templateWindows under the negated id to share one cache
        for (Set<Long> c : chunks(osIds)) {
            for (Row r : HaloDb.query("SELECT g.id, g.display_name, c.name AS category FROM cloud.guest_os g LEFT JOIN cloud.guest_os_category c ON g.category_id = c.id WHERE g.id IN (" + inList(c) + ")")) {
                templateWindows.put(-r.lng("id"), isWindows(r.str("display_name"), r.str("category")));
            }
        }
        for (Set<Long> c : chunks(tplIds)) {
            for (Row r : HaloDb.query("SELECT t.id, g.display_name, c.name AS category FROM cloud.vm_template t LEFT JOIN cloud.guest_os g ON t.guest_os_id = g.id "
                    + "LEFT JOIN cloud.guest_os_category c ON g.category_id = c.id WHERE t.id IN (" + inList(c) + ")")) {
                templateWindows.put(r.lng("id"), isWindows(r.str("display_name"), r.str("category")));
            }
        }
        lookup("Volume", "cloud.volumes", "name", volIds);
        lookup("PublicIpAddress", "cloud.user_ip_address", "public_ip_address", ipIds);
        lookup("Vpc", "cloud.vpc", "name", vpcIds);
    }

    private void lookup(String type, String table, String nameCol, Set<Long> ids) {
        for (Set<Long> c : chunks(ids)) {
            for (Row r : HaloDb.query("SELECT id, uuid, " + nameCol + " AS nm FROM " + table + " WHERE id IN (" + inList(c) + ")")) {
                others.put(type + ":" + r.lng("id"), new String[] {r.str("uuid"), r.str("nm")});
            }
        }
    }

    static boolean isWindows(String osName, String category) {
        return (category != null && category.equalsIgnoreCase("Windows")) || (osName != null && osName.toLowerCase(java.util.Locale.ROOT).contains("windows"));
    }

    private UsageRow toRow(Raw r) {
        UsageRow u = new UsageRow().setUsageType(r.type).setStart(r.start).setHours(r.hours).setCpu(r.cpu).setMemoryMb(r.memory).setSizeBytes(r.size).setAccountId(r.accountId)
                .setDomainId(r.domainId).setDomainUuid(domains.get(r.domainId)).setProjectUuid(projectsByAccount.get(r.accountId))
                .setOfferingUuid(r.offeringId == null ? null : offerings.get(r.offeringId));
        if (r.type == UsageRow.RUNNING_VM || r.type == UsageRow.ALLOCATED_VM) {
            u.setHypervisor(r.kind);
        }
        if (r.type == UsageRow.IP_ADDRESS) {
            u.setSystem(r.size != null && r.size == 1).setSourceNat("SourceNat".equals(r.kind));
        }
        // a user VM's usage record must not point at a system VM: some External VMs' records carry the console proxy's id (the row's own vm_name still names the VM)
        String[] vm = r.vmId == null ? null : vms.get(r.vmId);
        boolean unreliable = vm != null && vm[2] != null && !"User".equalsIgnoreCase(vm[2]) && r.type != UsageRow.VPC;
        if (r.cpu == null && r.offeringId != null && offeringCpuRam.containsKey(r.offeringId) && (r.type == UsageRow.RUNNING_VM || r.type == UsageRow.ALLOCATED_VM)) {
            u.setCpu(offeringCpuRam.get(r.offeringId)[0]);
        }
        if (r.memory == null && r.offeringId != null && offeringCpuRam.containsKey(r.offeringId) && (r.type == UsageRow.RUNNING_VM || r.type == UsageRow.ALLOCATED_VM)) {
            u.setMemoryMb(offeringCpuRam.get(r.offeringId)[1]);
        }
        if (r.vmId != null && unreliable) {
            u.setVmIdUnreliable(true).setResourceType("VirtualMachine").setResourceUuid("vmname:" + r.vmName).setResourceName(r.vmName);
            u.setWindows(r.templateId == null ? null : templateWindows.get(r.templateId));
        } else if (r.vmId != null) {
            u.setVmUuid(vm == null ? "vm:" + r.vmId : vm[0]).setResourceType("VirtualMachine").setResourceUuid(u.getVmUuid()).setResourceName(vm != null ? vm[1] : r.vmName);
            Object[] os = vmOs.get(r.vmId);
            Boolean win = r.templateId == null ? null : templateWindows.get(r.templateId);
            if (os != null && os[0] != null && templateWindows.containsKey(-((Long) os[0]))) {
                win = templateWindows.get(-((Long) os[0]));
            }
            u.setWindows(win).setSplaOverride(splaOverrides.get(r.vmId));
        } else {
            String type = r.type == UsageRow.VOLUME ? "Volume" : r.type == UsageRow.IP_ADDRESS ? "PublicIpAddress" : r.type == UsageRow.VPC ? "Vpc" : "Usage" + r.type;
            String[] o = others.get(type + ":" + r.usageId);
            u.setResourceType(type).setResourceUuid(o != null ? o[0] : type + ":" + r.usageId).setResourceName(o != null ? o[1] : null);
        }
        return u;
    }
}
