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
package org.apache.cloudstack.halopsa.provisioning;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import javax.inject.Inject;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.halopsa.core.HaloPsaCoreService;
import org.apache.cloudstack.halopsa.provisioning.exec.CloudStackDeployGateway;
import org.apache.cloudstack.halopsa.provisioning.exec.DeployGateway;
import org.apache.cloudstack.halopsa.provisioning.exec.EngineDeps;
import org.apache.cloudstack.halopsa.provisioning.exec.EngineSettings;
import org.apache.cloudstack.halopsa.provisioning.exec.EventSink;
import org.apache.cloudstack.halopsa.provisioning.exec.MappingAdmin;
import org.apache.cloudstack.halopsa.provisioning.exec.OrderEngine;
import org.apache.cloudstack.halopsa.provisioning.store.JdbcOrderStore;
import org.apache.cloudstack.halopsa.provisioning.store.OrderStore;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.BillingQuantities;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.user.Account;
import com.cloud.user.User;

/** Builds the order engine once the core beans are wired (the factory pattern of the core and assets lanes), and adapts the ConfigKeys, events and mapping service to it. */
public class ProvisioningWiring {
    private static final Logger LOG = LogManager.getLogger(ProvisioningWiring.class);

    @Inject
    private HaloClient client;
    @Inject
    private HaloWriter writer;
    @Inject
    private CustomerMappingService mappings;
    @Inject
    private HistoryService history;
    @Inject
    private HaloAlerts alerts;
    @Inject
    private HaloMetrics metrics;
    @Inject
    private List<TicketLinks> ticketLinks;
    @Inject
    private List<AssetLinks> assetLinks;
    @Inject
    private List<BillingQuantities> billingQuantities;
    @Inject
    private CloudStackDeployGateway gateway;
    @Inject
    private HaloPsaCoreService core;

    private final OrderStore store = new JdbcOrderStore();
    private OrderEngine engine;

    public void init() {
        EngineDeps deps = new EngineDeps(client, writer, mappings, history, alerts, metrics, first(ticketLinks, TicketLinks::isDefault), first(assetLinks, AssetLinks::isDefault),
                first(billingQuantities, BillingQuantities::isDefault), store, gateway, mappingAdmin(), events(), settings(), Clock.systemUTC());
        engine = new OrderEngine(deps);
    }

    /** The first non-default bean of an SPI list (else the default), looked up on use so a lane that starts later is still found. */
    private static <T> Supplier<T> first(List<T> beans, java.util.function.Predicate<T> isDefault) {
        return () -> {
            for (T b : beans) {
                if (!isDefault.test(b)) {
                    return b;
                }
            }
            return beans.get(0);
        };
    }

    public OrderEngine engine() {
        return engine;
    }

    public OrderStore store() {
        return store;
    }

    public DeployGateway gateway() {
        return gateway;
    }

    public EngineSettings settings() {
        return new EngineSettings() {
            @Override
            public Mode executionMode() {
                return Mode.parse(HaloProvisioningManagerImpl.ProvisioningMode.value(), Mode.OFF);
            }

            @Override
            public boolean requireApproval() {
                return !Boolean.FALSE.equals(HaloProvisioningManagerImpl.RequireApproval.value());
            }

            @Override
            public String approvalRule() {
                return HaloProvisioningManagerImpl.ApprovalRule.value();
            }

            @Override
            public boolean soStatusWriteback() {
                return Boolean.TRUE.equals(HaloProvisioningManagerImpl.SoStatusWriteback.value());
            }

            @Override
            public long soStatusInProgress() {
                return HaloProvisioningManagerImpl.SoStatusInProgress.value();
            }

            @Override
            public long soStatusReady() {
                return HaloProvisioningManagerImpl.SoStatusReady.value();
            }

            @Override
            public int jobTimeoutSeconds() {
                return HaloProvisioningManagerImpl.JobTimeout.value();
            }

            @Override
            public int limitsHeadroomPercent() {
                return HaloProvisioningManagerImpl.LimitsHeadroom.value();
            }

            @Override
            public int maxPerLine() {
                return HaloProvisioningManagerImpl.MaxPerLine.value();
            }

            @Override
            public Map<Long, String> componentItems() {
                Map<Long, String> m = new LinkedHashMap<>();
                for (String part : StringUtils.defaultString(HaloProvisioningManagerImpl.ComponentItems.value()).split(",")) {
                    String[] kv = part.trim().split("=", 2);
                    if (kv.length == 2) {
                        try {
                            m.put(Long.valueOf(kv[0].trim()), kv[1].trim().toLowerCase());
                        } catch (NumberFormatException e) {
                            LOG.warn("Ignoring component item '{}' in halopsa.provisioning.component.items", part);
                        }
                    }
                }
                return m;
            }

            @Override
            public Long defaultParentDomainId() {
                String uuid = HaloProvisioningManagerImpl.ParentDomain.value();
                if (StringUtils.isBlank(uuid)) {
                    return null;
                }
                Optional<DeployGateway.DomainInfo> d = gateway.domainByUuid(uuid.trim());
                return d.isPresent() ? d.get().id : null;
            }
        };
    }

    private MappingAdmin mappingAdmin() {
        return new MappingAdmin() {
            @Override
            public boolean isMapped(long domainId, long haloClientId) {
                for (MappingRow r : mappings.forClient(haloClientId, Instant.now())) {
                    if (r.getScope() == MappingRow.Scope.DOMAIN && r.getDomainId() != null && r.getDomainId() == domainId) {
                        return true;
                    }
                }
                return false;
            }

            @Override
            public void mapDomain(String domainUuid, long haloClientId) {
                CallContext.register(User.UID_SYSTEM, Account.ACCOUNT_ID_SYSTEM);
                try {
                    core.createMapping(domainUuid, null, null, null, haloClientId, "customer", Boolean.TRUE, null, null, null, null, "created by a provisioning order");
                } finally {
                    CallContext.unregister();
                }
            }
        };
    }

    private EventSink events() {
        return (type, description, userId) -> {
            long uid = userId != null ? userId : User.UID_SYSTEM;
            long account = Account.ACCOUNT_ID_SYSTEM;
            if (userId != null) {
                try {
                    account = CallContext.current().getCallingAccountId();
                } catch (RuntimeException e) {
                    LOG.debug("No calling account for event {}", type);
                }
            }
            ActionEventUtils.onCompletedActionEvent(uid, account, EventVO.LEVEL_INFO, type, description, null, null, 0);
        };
    }
}
