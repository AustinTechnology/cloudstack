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
package org.apache.cloudstack.halopsa.assets;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.apache.cloudstack.halopsa.assets.store.AssetLinkStore;
import org.apache.cloudstack.halopsa.assets.store.JdbcAssetLinkStore;
import org.apache.cloudstack.halopsa.assets.store.TypeMapStore;
import org.apache.cloudstack.halopsa.assets.sync.AssetSyncEngine;
import org.apache.cloudstack.halopsa.assets.sync.VmSource;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;

/** Builds the sync engine once the core beans are wired (same factory-bean pattern as the core lane). Also holds the in-memory dirty set. */
public class AssetWiring {
    @Inject
    private HaloClient client;
    @Inject
    private HaloWriter writer;
    @Inject
    private FeatureModes modes;
    @Inject
    private CustomerMappingService mappings;
    @Inject
    private HistoryService history;
    @Inject
    private HaloAlerts alerts;
    @Inject
    private HaloMetrics metrics;
    @Inject
    private VmSource vmSource;

    private final AssetLinkStore store = new JdbcAssetLinkStore();
    private final TypeMapStore typeMaps = new TypeMapStore();
    private final Set<Long> dirtyVmIds = ConcurrentHashMap.newKeySet();
    private AssetSyncEngine engine;

    public void init() {
        engine = new AssetSyncEngine(client, writer, modes, mappings, history, alerts, metrics, store, vmSource, typeMaps::load);
    }

    public AssetSyncEngine engine() {
        return engine;
    }

    public AssetLinkStore store() {
        return store;
    }

    public TypeMapStore typeMaps() {
        return typeMaps;
    }

    /** VM ids whose lifecycle changed since the last dirty run; filled by the message-bus subscriber without touching the database. */
    public Set<Long> dirtyVmIds() {
        return dirtyVmIds;
    }
}
