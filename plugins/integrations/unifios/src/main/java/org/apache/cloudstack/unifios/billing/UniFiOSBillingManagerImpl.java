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
package org.apache.cloudstack.unifios.billing;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingMeterSource;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.unifios.api.command.admin.ListUniFiOSBillingUsageCmd;
import org.apache.cloudstack.unifios.api.response.UniFiOSBillingUsageResponse;
import org.apache.cloudstack.unifios.billing.UsageCalculator.Usage;
import org.apache.cloudstack.unifios.core.Db;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.component.ManagerBase;

/**
 * Registers {@link UniFiOSMeterSource} with the HaloPSA registry at start (the Voice pattern: the registry is optional, a missing one is a warning) and
 * serves {@code listUniFiOSBillingUsage}.
 */
public class UniFiOSBillingManagerImpl extends ManagerBase implements UniFiOSBillingService {
    private static final Logger LOG = LogManager.getLogger(UniFiOSBillingManagerImpl.class);

    @Inject
    private UniFiOSMeterSource meterSource;
    @Autowired(required = false)
    private BillingMeterRegistry registry;

    @Override
    public boolean start() {
        if (registry == null) {
            LOG.warn("UniFi OS billing: no BillingMeterRegistry (HaloPSA module not loaded); the meter source is not registered");
        } else {
            registry.register(meterSource);
            LOG.info("UniFi OS billing: meter source '{}' registered", meterSource.key());
        }
        return true;
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListUniFiOSBillingUsageCmd.class);
        return cmds;
    }

    @Override
    public List<UniFiOSBillingUsageResponse> listUsage(LocalDate from, LocalDate to) {
        BillingPeriod p = new BillingPeriod("halo:" + from.toString().substring(0, 7), from.atStartOfDay().toInstant(ZoneOffset.UTC), to.atStartOfDay().toInstant(ZoneOffset.UTC));
        Usage u = meterSource.usage(p);
        List<UniFiOSBillingUsageResponse> out = new ArrayList<>();
        Map<Long, String[]> domains = new HashMap<>();
        Map<Long, String> mappings = new HashMap<>();
        boolean haloInstalled = Db.tableExists("halo_customer_mapping");
        for (BillingMeterSource.Row r : u.rows) {
            long d = r.domainId();
            String[] dom = domains.computeIfAbsent(d, k -> {
                Db.Row x = Db.queryOne(BillingSql.CS_DOMAIN, k);
                return x == null ? new String[] {null, "(domain " + k + " not found)"} : new String[] {x.str("uuid"), x.str("name")};
            });
            String mapping = mappings.computeIfAbsent(d, k -> haloInstalled ? mappingOf(k, p) : "unmapped");
            boolean excluded = !"mapped".equals(mapping);
            List<String> reasons = meterSource.reasons(p, u, d);
            out.add(UniFiOSBillingUsageResponse.of(p.key(), u.snapshotKey, dom[0], dom[1], r, mapping, excluded, reasons));
        }
        return out;
    }

    /** {@code mapped}, or why HaloPSA will leave the domain out: unmapped, internal, managed-service or not billable (RECON risk 8). */
    private static String mappingOf(long domainId, BillingPeriod p) {
        Db.Row m = Db.queryOne(BillingSql.CS_HALO_MAPPING, domainId, p.to(), p.from());
        if (m == null) {
            return "unmapped";
        }
        String cls = m.str("service_class");
        if (cls != null && !"customer".equals(cls)) {
            return cls;
        }
        return m.lng("billable", 1) == 0 ? "not-billable" : "mapped";
    }
}
