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

import org.apache.cloudstack.framework.config.ConfigKey;

/** Core ConfigKeys (DESIGN section 10). Declared by {@link HaloPsaCoreManagerImpl}; this holder only keeps the definitions together. Every feature defaults to off or dry-run. */
public final class HaloConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<String> WriteMode = new ConfigKey<>(CATEGORY, String.class, "halopsa.write.mode", "dryrun",
            "Global HaloPSA write mode: off, dryrun (record outbox rows, send nothing) or live. A feature runs at the lower of this and its own mode key.", true);
    public static final ConfigKey<Integer> CallsPerMinute = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.api.calls.per.minute", "60",
            "Halo API calls per minute shared by every HaloPSA feature (20% of the burst is kept for interactive portal calls)", true);
    public static final ConfigKey<Integer> TimeoutSeconds = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.api.timeout.seconds", "30",
            "Timeout of one Halo API call in seconds", true);
    public static final ConfigKey<Integer> PollSalesOrders = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.poll.salesorders.interval", "300",
            "Seconds between sales-order polls (registered by the provisioning lane)", true);
    public static final ConfigKey<Integer> PollTickets = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.poll.tickets.interval", "300",
            "Seconds between open-ticket polls (registered by the tickets lane)", true);
    public static final ConfigKey<Integer> PollClients = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.poll.clients.interval", "86400",
            "Seconds between refreshes of the Halo client cache", true);
    public static final ConfigKey<Integer> MetricsPort = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.metrics.port", "0",
            "Port of the HaloPSA Prometheus /metrics endpoint (0 = off). Applied at management-server start.", true);
    public static final ConfigKey<String> MetricsAllowed = new ConfigKey<>(CATEGORY, String.class, "halopsa.metrics.allowed.ips", "127.0.0.1",
            "Comma separated source addresses allowed to read the HaloPSA /metrics endpoint", true);

    private HaloConfig() {
    }
}
