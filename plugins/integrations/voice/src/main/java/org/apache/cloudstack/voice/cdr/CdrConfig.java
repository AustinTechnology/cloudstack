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
package org.apache.cloudstack.voice.cdr;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import org.apache.cloudstack.framework.config.ConfigKey;

/**
 * The CDR lane's ConfigKeys (DESIGN 1.4). Core owns {@code voice.international.alert.amount} and the other shared keys; this class does not register
 * them again.
 */
public final class CdrConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<String> Timezone = new ConfigKey<>(CATEGORY, String.class, "voice.cdr.timezone", "Australia/Brisbane",
            "Time zone of the CDR Date Time field. OTW's is AEST, a fixed UTC+10 with no daylight saving: do not use a DST zone such as Australia/Melbourne.", true);
    public static final ConfigKey<Integer> SettleMinutes = new ConfigKey<>(CATEGORY, Integer.class, "voice.cdr.settle.minutes", "60",
            "How long after a carrier date's or period's end a CDR fetch must have started to count as covering it (period readiness).", true);
    public static final ConfigKey<Integer> InvoiceAlertHours = new ConfigKey<>(CATEGORY, Integer.class, "voice.cdr.invoice.alert.hours", "48",
            "Raise an alert when no new OTW invoice has been seen this many hours after 00:00 AEST on the 28th (reconciliation only, billing does not wait).", true);
    public static final ConfigKey<String> BillingStart = new ConfigKey<>(CATEGORY, String.class, "voice.billing.start", "2026-12-01T00:00:00Z",
            "First instant billed (ISO instant). Calls before it are never billed: they were billed by hand.", true);
    public static final ConfigKey<Boolean> NetsipRetired = new ConfigKey<>(CATEGORY, Boolean.class, "voice.billing.netsip.retired", "false",
            "Go-live guard. While false, Voice lines can only be dry-run in HaloPSA.", true);
    public static final ConfigKey<Integer> CdrInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.cdr.interval", "3600",
            "Seconds between CDR imports (export plus uninvoiced). 0 disables the stream.", true);
    public static final ConfigKey<Integer> ReconcileInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.sync.cdr_reconcile.interval", "3600",
            "Seconds between invoice-reconciliation checks. The run itself looks only from the 28th until the new invoice is seen, then once a day. 0 disables the stream.", true);

    private CdrConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {Timezone, SettleMinutes, InvoiceAlertHours, BillingStart, NetsipRetired, CdrInterval, ReconcileInterval};
    }

    public static ZoneId carrierZone() {
        try {
            return ZoneId.of(Timezone.value());
        } catch (RuntimeException e) {
            return CdrTime.DEFAULT_CARRIER_ZONE;
        }
    }

    public static Instant billingStart() {
        try {
            return Instant.parse(BillingStart.value());
        } catch (RuntimeException e) {
            return Instant.parse("2026-12-01T00:00:00Z");
        }
    }

    public static Duration settle() {
        Integer m = SettleMinutes.value();
        return Duration.ofMinutes(m == null ? 60 : m);
    }

    public static Duration seconds(ConfigKey<Integer> key) {
        Integer s = key.value();
        return Duration.ofSeconds(s == null ? 0 : s);
    }
}
