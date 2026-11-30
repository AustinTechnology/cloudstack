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
package org.apache.cloudstack.voice.core;

import org.apache.cloudstack.framework.config.ConfigKey;

/**
 * Core-owned ConfigKeys (DESIGN 1.4): the per-domain switches, the limits, the area modes read by {@code WriteGuard}, the OTW budget and
 * the job timeouts. Lanes read these keys from here and register only their own streams' intervals and area-specific keys. All keys are
 * {@code Advanced}; Domain-scoped keys are set per customer in the stock Domain Settings tab.
 */
public final class VoiceConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Boolean> Enabled = new ConfigKey<>(CATEGORY, Boolean.class, "voice.enabled", "false",
            "Per-customer Voice rollout switch. When false, customer commands refuse with 'Voice is not enabled for this domain' and list commands return nothing. Admins are not affected.",
            true, ConfigKey.Scope.Domain);

    // ---- self-service switches (D15, D16); all default to admin-only except destinations and PSTN
    public static final ConfigKey<String> SelfServiceDestinations = new ConfigKey<>(CATEGORY, String.class, "voice.selfservice.destinations",
            "trunk,dialplan,callflow,voicemail,fax,hangup,pstn",
            "Destination classes a Domain Admin may route a number to. Free-form SIP URIs stay admin-only.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<String> SelfServicePstnCountries = new ConfigKey<>(CATEGORY, String.class, "voice.selfservice.pstn.countries", "AU",
            "Comma separated ISO country codes a Domain Admin may forward to over the PSTN. Premium (19xx) and satellite (014x) AU numbers are always refused.",
            true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Boolean> SelfServiceTrunkEdit = new ConfigKey<>(CATEGORY, Boolean.class, "voice.selfservice.trunk.edit", "false",
            "Domain Admins may edit their trunks' alias, caller ID, subnets, IP authentication and channel limit.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Boolean> SelfServiceTrunkCredentials = new ConfigKey<>(CATEGORY, Boolean.class, "voice.selfservice.trunk.credentials", "false",
            "Domain Admins may rotate and reveal their trunks' SIP passwords. Each reveal is an event.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Boolean> SelfServicePhoneExtension = new ConfigKey<>(CATEGORY, Boolean.class, "voice.selfservice.phone.extension", "false",
            "Domain Admins may change a deskphone's extension on the same PBX. Moving between PBXs stays admin-only.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Boolean> SelfServiceIpndEdit = new ConfigKey<>(CATEGORY, Boolean.class, "voice.selfservice.ipnd.edit", "false",
            "Domain Admins may change a number's emergency (IPND) location to another location of their domain.", true, ConfigKey.Scope.Domain);

    // ---- limits (DESIGN 5.3); -1 = unlimited, a domain value overrides the global default
    public static final ConfigKey<Integer> LimitTrunks = new ConfigKey<>(CATEGORY, Integer.class, "voice.limit.trunks", "-1",
            "Maximum trunks (SIP and Teams) of a domain and its children. -1 is unlimited. The global value is the default for every domain.", true,
            ConfigKey.Scope.Domain);
    public static final ConfigKey<Integer> LimitDids = new ConfigKey<>(CATEGORY, Integer.class, "voice.limit.dids", "-1",
            "Maximum numbers of a domain and its children (a range counts its size). -1 is unlimited.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Integer> LimitChannels = new ConfigKey<>(CATEGORY, Integer.class, "voice.limit.channels", "-1",
            "Maximum channels across the SIP and Teams DR trunks of a domain and its children. -1 is unlimited.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Integer> LimitPbxs = new ConfigKey<>(CATEGORY, Integer.class, "voice.limit.pbxs", "-1",
            "Maximum PBXs of a domain and its children. -1 is unlimited.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<Integer> LimitPhones = new ConfigKey<>(CATEGORY, Integer.class, "voice.limit.phones", "-1",
            "Maximum deskphones of a domain and its children. -1 is unlimited.", true, ConfigKey.Scope.Domain);

    /** Money is a decimal string so no double ever reaches rating or billing code; the CDR lane parses it with BigDecimal. */
    public static final ConfigKey<String> InternationalAlertAmount = new ConfigKey<>(CATEGORY, String.class, "voice.international.alert.amount", "100",
            "Alert (type 122, once per period) when a customer's rated International charges in the open Halo period pass this amount, ex GST. 0 turns the alert off. It never blocks calls.",
            true, ConfigKey.Scope.Domain);

    public static final ConfigKey<String> NotificationEmails = new ConfigKey<>(CATEGORY, String.class, "voice.notification.emails", "",
            "Who gets port-completion, PBX-down and watchdog notices (comma separated).", true, ConfigKey.Scope.Domain);

    // ---- modes (DESIGN 9.5): off, dryrun (record the payload, send nothing) or live
    public static final ConfigKey<String> NumbersMode = new ConfigKey<>(CATEGORY, String.class, "voice.numbers.mode", "dryrun",
            "Numbers area write mode: off, dryrun or live.", true);
    public static final ConfigKey<String> OrderingMode = new ConfigKey<>(CATEGORY, String.class, "voice.ordering.mode", "dryrun",
            "Ordering area write mode: off, dryrun or live. Orders are billable.", true);
    public static final ConfigKey<String> PbxMode = new ConfigKey<>(CATEGORY, String.class, "voice.pbx.mode", "dryrun",
            "PBX area write mode: off, dryrun or live. Also governs the setup-wizard watchdog's VM stop.", true);
    public static final ConfigKey<String> PbxTimezone = new ConfigKey<>(CATEGORY, String.class, "voice.pbx.timezone", "UTC+8 Australia/Perth",
            "Timezone label sent to a new PBX at initial setup, in the PSE's own format (offset, space, Area/City).", true);
    public static final ConfigKey<String> PhonesMode = new ConfigKey<>(CATEGORY, String.class, "voice.phones.mode", "dryrun",
            "Deskphone area write mode: off, dryrun or live.", true);
    public static final ConfigKey<String> WriteAllowlist = new ConfigKey<>(CATEGORY, String.class, "voice.write.allowlist", "",
            "LAB ONLY. Comma separated vendor object keys (for example trunk:76778,did:61862884915,dialplan:6002). When set, a live write to any other key is refused. Leave empty in production.",
            true);

    // ---- OTW session and budget (DESIGN 3.3)
    public static final ConfigKey<Integer> OtwBudgetPerMinute = new ConfigKey<>(CATEGORY, Integer.class, "voice.otw.budget.per.minute", "20",
            "OTW portal requests per minute per provider, shared by the pollers and by user actions.", true);
    public static final ConfigKey<Integer> OtwLoginMaxPerHour = new ConfigKey<>(CATEGORY, Integer.class, "voice.otw.login.max.per.hour", "4",
            "Refuse further OTW logins (and raise an alert) once this many happened in an hour.", true);
    public static final ConfigKey<Integer> JobTimeoutSeconds = new ConfigKey<>(CATEGORY, Integer.class, "voice.job.timeout.seconds", "300",
            "The default bounded poll for async vendor jobs.", true);
    public static final ConfigKey<Integer> YeastarPollInterval = new ConfigKey<>(CATEGORY, Integer.class, "voice.yeastar.poll.interval", "300",
            "Seconds between Yeastar PBX read polls (0 disables them).", true);

    private VoiceConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {Enabled, SelfServiceDestinations, SelfServicePstnCountries, SelfServiceTrunkEdit, SelfServiceTrunkCredentials,
            SelfServicePhoneExtension, SelfServiceIpndEdit, LimitTrunks, LimitDids, LimitChannels, LimitPbxs, LimitPhones, InternationalAlertAmount, NotificationEmails,
            NumbersMode, OrderingMode, PbxMode, PbxTimezone, PhonesMode, WriteAllowlist, OtwBudgetPerMinute, OtwLoginMaxPerHour, JobTimeoutSeconds,
            YeastarPollInterval};
    }
}
