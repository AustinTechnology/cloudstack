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
package org.apache.cloudstack.halopsa.tickets;

import java.time.Instant;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.spi.AssetLinks;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.tickets.engine.Ports;
import org.apache.cloudstack.halopsa.tickets.engine.RuleEngine;
import org.apache.cloudstack.halopsa.tickets.halo.HaloTicketOps;
import org.apache.cloudstack.halopsa.tickets.source.AlertSource;
import org.apache.cloudstack.halopsa.tickets.source.MaintenanceJdbc;
import org.apache.cloudstack.halopsa.tickets.source.ProbeJdbc;
import org.apache.cloudstack.halopsa.tickets.source.TargetsJdbc;
import org.apache.cloudstack.halopsa.tickets.store.LinkHistory;
import org.apache.cloudstack.halopsa.tickets.store.LinkStoreJdbc;
import org.apache.cloudstack.halopsa.tickets.store.RuleStore;

/** Builds the lane's objects once the SPI beans they depend on are wired (the pattern core uses in {@code CoreWiring}). */
public class TicketsWiring {
    @Inject
    private HaloWriter writer;
    @Inject
    private HaloClient client;
    @Inject
    private FeatureModes modes;
    @Inject
    private HaloMetrics metrics;
    @Inject
    private HistoryService history;
    @Inject
    private CustomerMappingService mapping;
    @Inject
    private List<AssetLinks> assets;

    private RuleStore rules;
    private LinkStoreJdbc links;
    private HaloTicketOps ops;
    private Ports.Targets targets;
    private RuleEngine engine;
    private TicketMonitor monitor;
    private Instant started;

    public void init() {
        started = Instant.now();
        rules = new RuleStore();
        links = new LinkStoreJdbc();
        ops = new HaloTicketOps(writer, client, () -> assets, () -> TicketConfig.SourceId.value() == null ? 2 : TicketConfig.SourceId.value());
        targets = new TargetsJdbc(mapping, () -> TicketConfig.InternalClient.value());
        Ports.History hist = new LinkHistory(history);
        RuleEngine.Settings settings = new RuleEngine.Settings() {
            @Override
            public int maxPerTick() {
                return TicketConfig.MaxPerTick.value() == null ? 20 : TicketConfig.MaxPerTick.value();
            }

            @Override
            public int maxPerClientHour() {
                return TicketConfig.MaxPerClientHour.value() == null ? 5 : TicketConfig.MaxPerClientHour.value();
            }

            @Override
            public Instant startupCutoff() {
                return started.minusSeconds(TicketConfig.StartupGrace.value() == null ? 600 : TicketConfig.StartupGrace.value());
            }
        };
        engine = new RuleEngine(links, targets, new MaintenanceJdbc(), ops, hist, settings, metrics, Instant::now);
        monitor = new TicketMonitor(new AlertSource(), rules, engine, new ProbeJdbc(), targets, modes, metrics, client, hist, started,
                () -> TicketConfig.StartupGrace.value() == null ? 600 : TicketConfig.StartupGrace.value());
    }

    public RuleStore rules() {
        return rules;
    }

    public LinkStoreJdbc links() {
        return links;
    }

    public HaloTicketOps ops() {
        return ops;
    }

    public TicketMonitor monitor() {
        return monitor;
    }
}
