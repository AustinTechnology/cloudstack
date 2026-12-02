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

import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.spi.LicensingProviders;
import org.apache.cloudstack.licensing.spi.OsClassification;
import org.apache.cloudstack.licensing.spi.VmFact;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The sampler (DESIGN 4.1). One read of the VM records per tick, upserted as one row per VM per GMT day ({@code spla_vm_day}) and one per VM and host
 * ({@code spla_vm_host_day}). It counts hours, not ticks: a second tick in the same hour changes nothing, so a manual refresh never double counts. The
 * VM record is the source (every VM has {@code cpunumber} in its details or its offering); usage rows are not read.
 */
public class VmSampler {
    private static final Logger LOG = LogManager.getLogger(VmSampler.class);

    /** The audited statement: real table and column names of the 4.23 schema. */
    static final String READ_VMS = "SELECT v.id AS vm_id, v.uuid AS vm_uuid, v.name AS vm_name, v.domain_id AS domain_id, v.account_id AS account_id, "
            + "v.guest_os_id AS guest_os_id, v.state AS state, v.host_id AS host_id, so.cpu AS offering_cpu, g.display_name AS os_name, gc.name AS os_category, "
            + "dc.value AS cpu_number, dm.value AS adopt_manifest, dl.value AS halo_spla "
            + "FROM cloud.vm_instance v "
            + "LEFT JOIN cloud.service_offering so ON so.id = v.service_offering_id "
            + "LEFT JOIN cloud.guest_os g ON g.id = v.guest_os_id "
            + "LEFT JOIN cloud.guest_os_category gc ON gc.id = g.category_id "
            + "LEFT JOIN cloud.vm_instance_details dc ON dc.vm_id = v.id AND dc.name = 'cpuNumber' "
            + "LEFT JOIN cloud.vm_instance_details dm ON dm.vm_id = v.id AND dm.name = 'External:adopt_manifest_json' "
            + "LEFT JOIN cloud.vm_instance_details dl ON dl.vm_id = v.id AND dl.name = 'halo.billing.spla' "
            + "WHERE v.type = 'User' AND v.removed IS NULL AND v.state NOT IN ('Destroyed', 'Expunging', 'Expunged')";

    /** Counts a sample once per hour: samples and running_samples move only when the hour changes (assignments run left to right, last_sample last). */
    static final String UPSERT_VM_DAY = "INSERT INTO cloud.spla_vm_day (day, vm_id, vm_uuid, vm_name, domain_id, account_id, guest_os_id, os_class, os_source, exempt_reason, "
            + "vcpu, vcpu_source, samples, running_samples, hours, gap, first_sample, last_sample, state_at_last) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,1,?,1,0,?,?,?) "
            + "ON DUPLICATE KEY UPDATE "
            + "samples = IF(HOUR(last_sample) <> HOUR(VALUES(last_sample)), samples + 1, samples), "
            + "running_samples = IF(HOUR(last_sample) <> HOUR(VALUES(last_sample)), running_samples + VALUES(running_samples), GREATEST(running_samples, VALUES(running_samples))), "
            + "hours = HOUR(VALUES(last_sample)) - HOUR(first_sample) + 1, "
            + "gap = IF(samples < HOUR(VALUES(last_sample)) - HOUR(first_sample) + 1, 1, 0), "
            + "vm_name = VALUES(vm_name), domain_id = VALUES(domain_id), account_id = VALUES(account_id), guest_os_id = VALUES(guest_os_id), os_class = VALUES(os_class), "
            + "os_source = VALUES(os_source), exempt_reason = VALUES(exempt_reason), vcpu = VALUES(vcpu), vcpu_source = VALUES(vcpu_source), "
            + "state_at_last = VALUES(state_at_last), last_sample = VALUES(last_sample)";

    static final String UPSERT_HOST_DAY = "INSERT INTO cloud.spla_vm_host_day (day, vm_id, host_id, samples, last_sample) VALUES (?,?,?,1,?) "
            + "ON DUPLICATE KEY UPDATE samples = IF(HOUR(last_sample) <> HOUR(VALUES(last_sample)), samples + 1, samples), last_sample = VALUES(last_sample)";

    @Inject
    private LicensingProviders providers;

    static boolean running(String state) {
        return "Running".equals(state) || "Migrating".equals(state);
    }

    /** One tick. Returns the number of VMs sampled. */
    public int sample(Instant now) {
        LocalDate day = now.atZone(ZoneOffset.UTC).toLocalDate();
        List<Row> vms = LicensingDb.query(READ_VMS);
        LicensingDb.transaction((Connection c) -> {
            for (Row r : vms) {
                Map<String, String> details = new HashMap<>();
                putIfPresent(details, "cpuNumber", r.str("cpu_number"));
                putIfPresent(details, "External:adopt_manifest_json", r.str("adopt_manifest"));
                putIfPresent(details, "halo.billing.spla", r.str("halo_spla"));
                VmFact fact = new VmFact(r.lng("vm_id", 0), r.str("vm_uuid"), r.str("vm_name"), r.lng("domain_id", 0), r.lng("guest_os_id"), r.str("os_name"),
                        r.str("os_category"), details);
                OsClassification oc = classify(fact, day);
                VcpuLadder.Cores cores = VcpuLadder.resolve(r.integer("offering_cpu"), r.str("cpu_number"), r.str("adopt_manifest"));
                LicensingDb.update(c, UPSERT_VM_DAY, day, fact.vmId(), fact.vmUuid(), fact.name(), fact.domainId(), r.lng("account_id"), fact.guestOsId(), oc.osClass(), oc.source(),
                        oc.exemptReason(), cores.vcpu, cores.source, running(r.str("state")) ? 1 : 0, now, now, r.str("state"));
                if (r.lng("host_id") != null) {
                    LicensingDb.update(c, UPSERT_HOST_DAY, day, fact.vmId(), r.lng("host_id"), now);
                }
            }
            return null;
        });
        LOG.debug("Licensing sampler: {} VMs for {}", vms.size(), day);
        return vms.size();
    }

    private OsClassification classify(VmFact fact, LocalDate day) {
        try {
            OsClassification oc = providers.os().classify(fact, day);
            return oc == null ? new OsClassification(OsClassification.UNKNOWN, "provider_none") : oc;
        } catch (RuntimeException e) {
            LOG.warn("OS classification failed for VM {}: {}", fact.vmUuid(), e.getMessage());
            return new OsClassification(OsClassification.UNKNOWN, "provider_error");
        }
    }

    private static void putIfPresent(Map<String, String> m, String k, String v) {
        if (v != null) {
            m.put(k, v);
        }
    }
}
