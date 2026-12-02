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
package org.apache.cloudstack.licensing.directory;

import org.apache.cloudstack.framework.config.ConfigKey;

/** ConfigKeys of the directory lane (DESIGN 2.3, 2.4). The Graph secret is {@code Secure}: stored encrypted, set only by updateSplaDirectoryCredentials. */
public final class DirectoryConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<String> Mode = new ConfigKey<>(CATEGORY, String.class, "licensing.directory.mode", "off",
            "Directory reads (Microsoft Graph, read only): off makes no Graph call at all, live reads each enabled source daily and on request. Any other value is treated as off.", true);

    public static final ConfigKey<Integer> ReadHourGmt = new ConfigKey<>(CATEGORY, Integer.class, "licensing.directory.read.hour.gmt", "18",
            "GMT hour (0-23) from which the daily directory read of each source runs. 18 is 02:00 AWST.", true);

    public static final ConfigKey<String> GraphClientId = new ConfigKey<>(CATEGORY, String.class, "licensing.graph.client.id", "",
            "Application (client) id of the multi-tenant Graph app used for the directory reads. Set with updateSplaDirectoryCredentials.", true);

    public static final ConfigKey<String> GraphClientSecret = new ConfigKey<>("Secure", String.class, "licensing.graph.client.secret", "",
            "Client secret of the Graph app. Write only: set with updateSplaDirectoryCredentials, never returned or logged.", true);

    private DirectoryConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {Mode, ReadHourGmt, GraphClientId, GraphClientSecret};
    }

    public static boolean live() {
        return "live".equalsIgnoreCase(String.valueOf(Mode.value()).trim());
    }
}
