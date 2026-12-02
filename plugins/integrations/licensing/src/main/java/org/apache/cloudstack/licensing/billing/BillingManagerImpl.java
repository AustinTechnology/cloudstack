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
package org.apache.cloudstack.licensing.billing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.licensing.billing.api.command.ListSplaBillSnapshotsCmd;
import org.apache.cloudstack.licensing.billing.api.response.SplaBillSnapshotResponse;
import org.apache.cloudstack.licensing.core.LicensingAccess;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.core.SchemaInstaller;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;

/**
 * The billing lane (DESIGN 9): registers {@link LicensingMeterSource} with HaloPSA's meter registry and serves {@code listSplaBillSnapshots}. The registry bean is
 * declared in HaloPSA's core context, so Licensing loads and runs without HaloPSA and simply has no billing then (logged once at start).
 */
public class BillingManagerImpl extends ManagerBase implements BillingService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(BillingManagerImpl.class);

    @Inject
    private BillingStore store;
    @Inject
    private LicensingMeterSource meterSource;
    @Inject
    private LicensingAccess access;
    @Inject
    private DomainDao domainDao;
    @Autowired(required = false)
    private BillingMeterRegistry registry;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        return true;
    }

    @Override
    public boolean start() {
        if (registry != null) {
            registry.register(meterSource);
            LOG.info("Licensing registered as the HaloPSA billing meter source '{}'", meterSource.key());
        } else {
            LOG.warn("The HaloPSA meter registry is not available: Licensing cannot contribute billing quantities");
        }
        return true;
    }

    @Override
    public List<SplaBillSnapshotResponse> listSnapshots(String period, String domainUuid, String state) {
        access.requireAdmin();
        Long domainId = null;
        if (domainUuid != null) {
            Domain d = domainDao.findByUuid(domainUuid);
            if (d == null) {
                throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Unknown domain " + domainUuid);
            }
            domainId = d.getId();
        }
        if (state != null && !state.matches("previewed|applied|superseded")) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "state must be previewed, applied or superseded");
        }
        List<SplaBillSnapshotResponse> out = new ArrayList<>();
        for (Row r : store.list(period, domainId, state)) {
            SplaBillSnapshotResponse s = new SplaBillSnapshotResponse();
            s.setSnapshotKey(r.str("snapshot_key"));
            s.setPeriod(r.str("period_key"));
            Domain d = domainDao.findByIdIncludingRemoved(r.lng("domain_id", 0));
            s.setDomainId(d == null ? null : d.getUuid());
            s.setDomainName(d == null ? null : d.getName());
            s.setMeterKey(r.str("meter_key"));
            s.setQuantity(r.dec("quantity").stripTrailingZeros().toPlainString());
            s.setRawQuantity(r.dec("raw_quantity").stripTrailingZeros().toPlainString());
            s.setState(r.str("state"));
            s.setCreated(r.instant("created") == null ? null : Date.from(r.instant("created")));
            s.setApplied(r.instant("applied") == null ? null : Date.from(r.instant("applied")));
            s.setRunUuid(r.str("run_uuid"));
            out.add(s);
        }
        return out;
    }

    @Override
    public List<Class<?>> getCommands() {
        return Collections.<Class<?>>singletonList(ListSplaBillSnapshotsCmd.class);
    }

    @Override
    public String getConfigComponentName() {
        return BillingService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return BillingConfig.all();
    }
}
