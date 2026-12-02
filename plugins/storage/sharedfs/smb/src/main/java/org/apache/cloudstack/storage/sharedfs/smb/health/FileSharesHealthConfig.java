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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import org.apache.cloudstack.framework.config.ConfigKey;

/** Settings of the health lane (DESIGN 9.4). All are global. */
public final class FileSharesHealthConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Integer> Interval = new ConfigKey<>(CATEGORY, Integer.class, "fileshares.health.interval", "60",
            "Seconds between two status polls of the running file servers (minimum 15). Applied at the next poll.", true);
    public static final ConfigKey<Integer> DownFailures = new ConfigKey<>(CATEGORY, Integer.class, "fileshares.health.down.failures", "3",
            "Consecutive failed status polls after which a file server is marked down and a File Shares alert is raised.", true);
    public static final ConfigKey<Integer> CapacityAlertPercent = new ConfigKey<>(CATEGORY, Integer.class, "fileshares.capacity.alert.percent", "90",
            "A File Shares alert is raised when the data disk of a file server is at least this percent full (0 = never).", true);
    public static final ConfigKey<Integer> MetricsPort = new ConfigKey<>(CATEGORY, Integer.class, "fileshares.metrics.port", "0",
            "Port of the File Shares Prometheus /metrics endpoint (0 = off). Applied at management-server start.", false);
    public static final ConfigKey<String> MetricsAllowed = new ConfigKey<>(CATEGORY, String.class, "fileshares.metrics.allowed", "127.0.0.1",
            "Comma separated IP addresses and IPv4 CIDRs that may read the File Shares /metrics endpoint. Empty: nobody. Applied on every request.", true);

    private FileSharesHealthConfig() {
    }

    public static ConfigKey<?>[] keys() {
        return new ConfigKey<?>[] {Interval, DownFailures, CapacityAlertPercent, MetricsPort, MetricsAllowed};
    }
}
