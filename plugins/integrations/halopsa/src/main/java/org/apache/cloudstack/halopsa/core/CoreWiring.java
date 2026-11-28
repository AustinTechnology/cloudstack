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
package org.apache.cloudstack.halopsa.core;

import javax.inject.Inject;

import org.apache.cloudstack.framework.config.dao.ConfigurationDao;
import org.apache.cloudstack.halopsa.core.client.CallBudget;
import org.apache.cloudstack.halopsa.core.client.HaloRestClient;
import org.apache.cloudstack.halopsa.core.client.HaloTokenCache;
import org.apache.cloudstack.halopsa.core.outbox.OutboxWriter;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.Mode;

/**
 * Builds the shared client, mode and writer objects once the Spring beans they depend on are wired, and hands them to the context as the
 * {@code HaloClient}, {@code HaloWriter} and {@code FeatureModes} beans (see the factory-method beans in {@code spring-halopsa-core-context.xml}).
 */
public class CoreWiring {
    @Inject
    private ConfigurationDao configDao;
    @Inject
    private ProviderStore providers;
    @Inject
    private HaloMetrics metrics;
    @Inject
    private HistoryService history;

    private HaloTokenCache tokens;
    private HaloRestClient client;
    private FeatureModesImpl featureModes;
    private OutboxWriter writer;

    public void init() {
        tokens = new HaloTokenCache();
        CallBudget budget = new CallBudget(() -> HaloConfig.CallsPerMinute.value() == null ? 60 : HaloConfig.CallsPerMinute.value(), 10, System::currentTimeMillis, Thread::sleep);
        featureModes = new FeatureModesImpl(name -> configDao.getValue(name), HaloConfig.WriteMode::value);
        client = new HaloRestClient(providers::enabledConnection, tokens, budget, () -> HaloConfig.TimeoutSeconds.value() == null ? 30 : HaloConfig.TimeoutSeconds.value(),
                () -> Mode.parse(HaloConfig.WriteMode.value(), Mode.DRYRUN) == Mode.LIVE, metrics, Thread::sleep);
        writer = new OutboxWriter(featureModes, client, providers::enabledId, history, metrics);
    }

    public HaloRestClient restClient() {
        return client;
    }

    public HaloClient client() {
        return client;
    }

    public HaloWriter writer() {
        return writer;
    }

    public FeatureModes featureModes() {
        return featureModes;
    }

    public HaloTokenCache tokens() {
        return tokens;
    }
}
