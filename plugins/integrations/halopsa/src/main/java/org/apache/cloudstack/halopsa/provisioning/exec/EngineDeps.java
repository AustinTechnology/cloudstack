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
package org.apache.cloudstack.halopsa.provisioning.exec;

import java.time.Clock;
import java.util.function.Supplier;

import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.provisioning.store.OrderStore;
import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.BillingQuantities;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.apache.cloudstack.halopsa.spi.TicketRef;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** The collaborators of the order engine and the step runner, plus the two helpers both use (History and the order ticket). */
public class EngineDeps {
    private static final Logger LOG = LogManager.getLogger(EngineDeps.class);
    public static final String HISTORY_TYPE = "Order";

    public final HaloClient halo;
    public final HaloWriter writer;
    public final CustomerMappingService mappings;
    public final HistoryService history;
    public final HaloAlerts alerts;
    public final HaloMetrics metrics;
    public final Supplier<TicketLinks> tickets;
    public final Supplier<AssetLinks> assets;
    public final Supplier<BillingQuantities> billing;
    public final OrderStore store;
    public final DeployGateway gw;
    public final MappingAdmin mapAdmin;
    public final EventSink events;
    public final EngineSettings settings;
    public final Clock clock;

    public EngineDeps(HaloClient halo, HaloWriter writer, CustomerMappingService mappings, HistoryService history, HaloAlerts alerts, HaloMetrics metrics, Supplier<TicketLinks> tickets,
            Supplier<AssetLinks> assets, Supplier<BillingQuantities> billing, OrderStore store, DeployGateway gw, MappingAdmin mapAdmin, EventSink events, EngineSettings settings, Clock clock) {
        this.halo = halo;
        this.writer = writer;
        this.mappings = mappings;
        this.history = history;
        this.alerts = alerts;
        this.metrics = metrics;
        this.tickets = tickets;
        this.assets = assets;
        this.billing = billing;
        this.store = store;
        this.gw = gw;
        this.mapAdmin = mapAdmin;
        this.events = events;
        this.settings = settings;
        this.clock = clock;
    }

    /** One History row on the order; never fails the caller. */
    public void hist(OrderRow o, String type, String text, Long userId) {
        try {
            history.record(HISTORY_TYPE, o.uuid, Feature.PROVISIONING, type, text, userId, null);
        } catch (RuntimeException e) {
            LOG.debug("Could not record order history: {}", e.getMessage());
        }
    }

    /** A private note on the order ticket, when there is one; never fails the caller. */
    public void note(OrderRow o, String text) {
        if (o.ticketLinkId == null || o.ticketLinkId <= 0) {
            return;
        }
        try {
            tickets.get().addNote(new TicketRef(o.ticketLinkId, o.haloTicketId), text, false);
        } catch (RuntimeException e) {
            LOG.warn("Could not add a note to the ticket of order {}: {}", o.uuid, e.getMessage());
        }
    }

    public void event(String type, String text, Long userId) {
        try {
            events.event(type, text, userId);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }
}
