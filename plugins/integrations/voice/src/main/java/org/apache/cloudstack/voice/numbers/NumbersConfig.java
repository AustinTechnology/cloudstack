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
package org.apache.cloudstack.voice.numbers;

import org.apache.cloudstack.framework.config.ConfigKey;

/**
 * The numbers lane's own ConfigKeys (DESIGN 1.4, 3.2): one interval per stream, in seconds, read on every tick; 0 disables the stream. The
 * self-service switches, the limits and the numbers mode belong to core and are not registered here.
 */
public final class NumbersConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Integer> RegistrationsInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.registrations.interval", "300",
            "Seconds between SIP trunk registration polls (also keeps the carrier session alive). 0 disables the stream.", true);
    public static final ConfigKey<Integer> TrunksInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.trunks.interval", "900",
            "Seconds between SIP trunk list syncs. 0 disables the stream.", true);
    public static final ConfigKey<Integer> DidsInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.dids.interval", "900",
            "Seconds between number list syncs. 0 disables the stream.", true);
    public static final ConfigKey<Integer> DidRoutingInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.did_routing.interval", "86400",
            "Seconds between full reads of every number's destinations (one page per number, at most 10 a minute). 0 disables the stream.", true);
    public static final ConfigKey<Integer> DialplansInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.dialplans.interval", "3600",
            "Seconds between dialplan syncs (the list, plus the details of a few stale dialplans each run). 0 disables the stream.", true);
    public static final ConfigKey<Integer> IpndInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.ipnd.interval", "3600",
            "Seconds between emergency (IPND) location syncs. 0 disables the stream.", true);
    public static final ConfigKey<Integer> CallflowsInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.callflows.interval", "86400",
            "Seconds between call flow syncs. 0 disables the stream.", true);
    public static final ConfigKey<Integer> TeamsInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.teams.interval", "3600",
            "Seconds between Teams Direct Routing and Operator Connect syncs. 0 disables the stream.", true);

    public static final ConfigKey<String> IpndLocIdProvider = new ConfigKey<>(CATEGORY, String.class, "voice.ipnd.locid.provider", "",
            "Site Connections provider (uuid) whose Carbon address search finds the nbn LocID of emergency locations. Empty: the only enabled Carbon "
                    + "provider; with several, search stays off until this is set (manual LocID entry still works).", true);

    private NumbersConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {RegistrationsInterval, TrunksInterval, DidsInterval, DidRoutingInterval, DialplansInterval, IpndInterval, CallflowsInterval, TeamsInterval, IpndLocIdProvider};
    }
}
