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

import org.apache.cloudstack.framework.config.ConfigKey;

/** ConfigKeys of the tickets lane (DESIGN section 10); declared by {@link HaloTicketManagerImpl}. */
public final class TicketConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<String> Mode = new ConfigKey<>(CATEGORY, String.class, "halopsa.tickets.mode", "off",
            "HaloPSA tickets mode: off, dryrun (evaluate alerts and record the tickets that would be raised) or live. The effective mode is the lower of this and halopsa.write.mode.", true);
    public static final ConfigKey<Integer> AlertTick = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.tickets.alert.tick", "60", "Seconds between evaluations of new CloudStack alerts and events", true);
    public static final ConfigKey<Integer> MaxPerTick = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.tickets.max.per.tick", "20", "Most tickets raised in one evaluation; the rest are flood-suppressed", true);
    public static final ConfigKey<Integer> MaxPerClientHour = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.tickets.max.per.client.hour", "5", "Most alert tickets raised for one Halo client per hour", true);
    public static final ConfigKey<Integer> StartupGrace = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.tickets.startup.grace.seconds", "600",
            "Alerts created more than this many seconds before the management server started are never ticketed", true);
    public static final ConfigKey<Long> InternalClient = new ConfigKey<>(CATEGORY, Long.class, "halopsa.tickets.internal.client.id", "12", "Halo client (Austin Technology) that receives internal alert tickets", true);
    public static final ConfigKey<Integer> SourceId = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.tickets.source.id", "2", "Halo request source id written on tickets CloudStack raises (2 = Auto, 1 = Web)", true);
    public static final ConfigKey<Boolean> PortalEnabled = new ConfigKey<>(CATEGORY, Boolean.class, "halopsa.portal.enabled", "false", "Show the HaloPSA ticket portal to this domain", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<String> PortalTicketTypes = new ConfigKey<>(CATEGORY, String.class, "halopsa.portal.ticket.types", "33,1", "Halo ticket type ids a customer may open from the portal", true);
    public static final ConfigKey<String> PortalVisibleTypes = new ConfigKey<>(CATEGORY, String.class, "halopsa.portal.visible.ticket.types", "33,1,4,34", "Halo ticket type ids a Domain Admin sees in the portal", true);
    public static final ConfigKey<String> ReplyOutcome = new ConfigKey<>(CATEGORY, String.class, "halopsa.portal.reply.outcome", "", "Halo action outcome written on a portal reply (blank = none)", true);

    private TicketConfig() {
    }

    public static java.util.Set<Long> ids(String csv) {
        java.util.Set<Long> out = new java.util.LinkedHashSet<>();
        if (csv != null) {
            for (String p : csv.split(",")) {
                try {
                    out.add(Long.parseLong(p.trim()));
                } catch (NumberFormatException e) {
                    // ignore blanks and junk
                }
            }
        }
        return out;
    }
}
