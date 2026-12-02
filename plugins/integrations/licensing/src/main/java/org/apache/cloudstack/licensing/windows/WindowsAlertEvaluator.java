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

import java.time.LocalDate;
import java.util.Set;
import java.util.TreeSet;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.core.LicensingAlerts;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.Domain;

/**
 * The windows lane's alert subjects (DESIGN 10), both transition-only through {@link LicensingAlerts#raiseOnSet}: a VM outside ROOT whose OS class is unknown
 * (it is neither counted nor billed), and a host that carried a Windows Server VM today without a physical-core profile (the host-core products cannot
 * count it). Each is cleared when the VM is classified or the profile exists.
 */
public class WindowsAlertEvaluator {
    private static final Logger LOG = LogManager.getLogger(WindowsAlertEvaluator.class);

    static final String UNKNOWN_OS_VMS = "SELECT vm_name FROM cloud.spla_vm_day WHERE day = ? AND os_class = 'unknown' AND domain_id <> ? ORDER BY vm_name";
    static final String HOSTS_WITHOUT_PROFILE = "SELECT DISTINCT h.name AS host_name FROM cloud.spla_vm_host_day x "
            + "JOIN cloud.spla_vm_day d ON d.day = x.day AND d.vm_id = x.vm_id JOIN cloud.host h ON h.id = x.host_id "
            + "WHERE x.day = ? AND d.os_class = 'windows_server' AND NOT EXISTS (SELECT 1 FROM cloud.spla_host p WHERE p.host_id = x.host_id AND p.removed IS NULL "
            + "AND p.valid_from <= ? AND (p.valid_to IS NULL OR p.valid_to > ?)) ORDER BY h.name";

    @Inject
    private LicensingAlerts alerts;

    public void run(LocalDate today) {
        try {
            unknownOs(today);
            hostCoresUnknown(today);
        } catch (RuntimeException e) {
            LOG.warn("Licensing windows alert evaluation failed: {}", e.getMessage());
        }
    }

    private void unknownOs(LocalDate today) {
        if (!Boolean.TRUE.equals(WindowsConfig.AlertUnknownOs.value())) {
            return;
        }
        Set<String> members = new TreeSet<>();
        for (Row r : LicensingDb.query(UNKNOWN_OS_VMS, today, Domain.ROOT_DOMAIN)) {
            members.add(r.str("vm_name"));
        }
        alerts.raiseOnSet("licensing.windows.unknown.os", members, "Licensing: VMs with an unknown operating system",
                added -> added.size() + " VM(s) have an unknown OS class, so they are not counted or billed until classified (set the guest OS type or updateSplaVmClass): "
                        + LicensingAlerts.named(added));
    }

    private void hostCoresUnknown(LocalDate today) {
        Set<String> members = new TreeSet<>();
        for (Row r : LicensingDb.query(HOSTS_WITHOUT_PROFILE, today, today, today)) {
            members.add(r.str("host_name"));
        }
        alerts.raiseOnSet("licensing.windows.host.cores", members, "Licensing: hosts carrying Windows VMs have no physical-core profile",
                added -> added.size() + " host(s) carried Windows Server VMs today but have no physical-core profile, so host-core products cannot count them (updateSplaHost): "
                        + LicensingAlerts.named(added));
    }
}
