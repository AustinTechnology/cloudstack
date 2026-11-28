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
package org.apache.cloudstack.halopsa.assets.plan;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;

/** The CloudStack attributes the plugin owns on a Halo VM asset (DESIGN 6.2), as the strings written to the mapped Halo fields. */
public final class AssetAttributes {
    public static final String UUID = "uuid";
    public static final String NAME = "name";
    public static final String DISPLAY_NAME = "displayname";
    public static final String INSTANCE_NAME = "instancename";
    public static final String STATE = "state";
    public static final String ZONE = "zone";
    public static final String HYPERVISOR = "hypervisor";
    public static final String CLUSTER = "cluster";
    public static final String VCPU = "vcpu";
    public static final String RAM_GB = "ramgb";
    public static final String DISK_GB = "diskgb";
    public static final String DISK_SSD = "disk.standardssd";
    public static final String DISK_PREMIUM_HDD = "disk.premiumhdd";
    public static final String DISK_STANDARD_HDD = "disk.standardhdd";
    public static final String NIC_IPS = "nicips";
    public static final String PUBLIC_IPS = "publicips";
    public static final String OS = "os";
    public static final String OFFERING = "offering";
    public static final String DOMAIN_PATH = "domainpath";
    public static final String ACCOUNT = "account";
    public static final String SERVICE_CLASS = "serviceclass";
    public static final String BACKUP_OFFERING = "backupoffering";
    public static final String CREATED = "created";
    /** Changes on every sync, so it is written but never part of the payload hash. */
    public static final String LAST_SYNCED = "lastsynced";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_INSTANT;
    private static final long MB_PER_GB = 1024L;

    private AssetAttributes() {
    }

    /** Disk tier of a disk offering name: ssd, premiumhdd, standardhdd or other. */
    public static String tierOf(String diskOfferingName) {
        String n = diskOfferingName == null ? "" : diskOfferingName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (n.contains("ssd")) {
            return DISK_SSD;
        }
        if (n.contains("premium") && n.contains("hdd")) {
            return DISK_PREMIUM_HDD;
        }
        if (n.contains("hdd")) {
            return DISK_STANDARD_HDD;
        }
        return "other";
    }

    /** Attribute values for a VM, in a fixed order. {@link #LAST_SYNCED} is included when {@code now} is given. */
    public static Map<String, String> of(VmSnapshot vm, String serviceClass, Instant now) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(UUID, vm.uuid);
        m.put(NAME, nz(vm.name));
        m.put(DISPLAY_NAME, nz(vm.displayName));
        m.put(INSTANCE_NAME, nz(vm.instanceName));
        m.put(STATE, nz(vm.state));
        m.put(ZONE, nz(vm.zone));
        m.put(HYPERVISOR, nz(vm.hypervisor));
        m.put(CLUSTER, nz(vm.cluster));
        m.put(VCPU, String.valueOf(vm.vcpu));
        m.put(RAM_GB, gb(vm.ramMb));
        long total = 0;
        long ssd = 0;
        long prem = 0;
        long std = 0;
        for (VmSnapshot.Disk d : vm.disks) {
            total += d.sizeGb;
            String t = d.tier == null ? tierOf(d.name) : d.tier;
            if (DISK_SSD.equals(t)) {
                ssd += d.sizeGb;
            } else if (DISK_PREMIUM_HDD.equals(t)) {
                prem += d.sizeGb;
            } else if (DISK_STANDARD_HDD.equals(t)) {
                std += d.sizeGb;
            }
        }
        m.put(DISK_GB, String.valueOf(total));
        m.put(DISK_SSD, String.valueOf(ssd));
        m.put(DISK_PREMIUM_HDD, String.valueOf(prem));
        m.put(DISK_STANDARD_HDD, String.valueOf(std));
        m.put(NIC_IPS, join(vm.nicIps));
        m.put(PUBLIC_IPS, join(vm.publicIps));
        m.put(OS, nz(vm.os != null ? vm.os : vm.template));
        m.put(OFFERING, nz(vm.serviceOffering));
        m.put(DOMAIN_PATH, nz(vm.domainPath));
        m.put(ACCOUNT, nz(vm.account));
        m.put(SERVICE_CLASS, nz(serviceClass));
        m.put(BACKUP_OFFERING, nz(vm.backupOffering));
        m.put(CREATED, vm.created == null ? "" : DATE.format(vm.created.atOffset(ZoneOffset.UTC)));
        if (now != null) {
            m.put(LAST_SYNCED, DATE.format(now.atOffset(ZoneOffset.UTC)));
        }
        return m;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String join(List<String> l) {
        return l == null ? "" : String.join(", ", l);
    }

    private static String gb(long mb) {
        long whole = mb / MB_PER_GB;
        long rest = mb % MB_PER_GB;
        return rest == 0 ? String.valueOf(whole) : String.format(Locale.ROOT, "%.2f", mb / (double) MB_PER_GB);
    }
}
