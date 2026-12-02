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
package org.apache.cloudstack.licensing.core;

import java.time.LocalDate;
import java.util.Set;
import java.util.TreeSet;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.assign.Assignment;
import org.apache.cloudstack.licensing.assign.AssignmentManager;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The core alert subjects of DESIGN 10: a declared core product on a VM whose core count is unknown, and an exemption whose Software Assurance ends within
 * 30 days. Lane subjects (unknown OS, host cores, directory read, report due) use {@link LicensingAlerts#raiseOnSet} from their own lanes. Each subject is a
 * set: the alert fires when a member appears and again when the set empties, never on the first evaluation after a restart.
 */
public class LicensingAlertEvaluator {
    private static final Logger LOG = LogManager.getLogger(LicensingAlertEvaluator.class);
    static final int SA_WARN_DAYS = 30;

    @Inject
    private LicensingAlerts alerts;
    @Inject
    private AssignmentManager assignments;
    @Inject
    private ProductStore products;

    public void run(LocalDate today) {
        try {
            declaredWithoutCores(today);
            saEnding(today);
        } catch (RuntimeException e) {
            LOG.warn("Licensing alert evaluation failed: {}", e.getMessage());
        }
    }

    private void declaredWithoutCores(LocalDate today) {
        Set<String> members = new TreeSet<>();
        for (Assignment a : assignments.inForce(today)) {
            if (!a.declaration() || !"vm".equals(a.scope) || a.vmId == null) {
                continue;
            }
            Product p = products.latest(a.productKey);
            if (p == null || !Product.VM_VCPU.equals(p.basis)) {
                continue;
            }
            Row v = LicensingDb.queryOne("SELECT vm_name, vcpu FROM cloud.spla_vm_day WHERE day = ? AND vm_id = ?", today, a.vmId);
            if (v != null && v.integer("vcpu") == null) {
                members.add(a.productKey + " on " + v.str("vm_name"));
            }
        }
        alerts.raiseOnSet("licensing.declared.no.cores", members, "Licensing: declared product on a VM with unknown cores",
                added -> added.size() + " declared product(s) sit on VMs whose core count is unknown, so they count 0: " + LicensingAlerts.named(added));
    }

    private void saEnding(LocalDate today) {
        Set<String> members = new TreeSet<>();
        for (Assignment a : assignments.inForce(today)) {
            if (a.declaration() || a.saEndDate == null) {
                continue;
            }
            if (!a.saEndDate.isBefore(today) && !a.saEndDate.isAfter(today.plusDays(SA_WARN_DAYS))) {
                members.add(a.productKey + " " + a.scope + (a.vmId != null ? " vm#" + a.vmId : " domain#" + a.domainId) + " (SA ends " + a.saEndDate + ")");
            }
        }
        alerts.raiseOnSet("licensing.sa.ending", members, "Licensing: Software Assurance ends within 30 days",
                added -> added.size() + " exemption(s) stop applying soon and the VMs will be counted again: " + LicensingAlerts.named(added));
    }
}
