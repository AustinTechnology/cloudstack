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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import javax.inject.Inject;

import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.voice.carrier.CarrierCallFlow;
import org.apache.cloudstack.voice.carrier.CarrierDialplan;
import org.apache.cloudstack.voice.carrier.CarrierDid;
import org.apache.cloudstack.voice.carrier.CarrierIpndLocation;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierTeams;
import org.apache.cloudstack.voice.carrier.CarrierTeamsProduct;
import org.apache.cloudstack.voice.carrier.CarrierTrunk;
import org.apache.cloudstack.voice.carrier.TrunkRegistration;
import org.apache.cloudstack.voice.carrier.otw.OtwNumbers;
import org.apache.cloudstack.voice.core.ProviderStore;
import org.apache.cloudstack.voice.numbers.NumbersStore.CallFlowRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.DialplanRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.DidRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.IpndRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.TrunkRow;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.SyncScheduler;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.VoiceBudgetException;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * The numbers streams (DESIGN 3.2): registrations, trunks, dids, did_routing, dialplans, ipnd, callflows and teams. Each run diffs the carrier's
 * list against the stored rows, writes one History line per vendor-side change, and marks an object that disappeared only after two consecutive
 * misses. A budget refusal skips the cycle quietly (core's scheduler); any other failure leaves the previous state untouched.
 */
public class NumbersSync {
    private static final Logger LOG = LogManager.getLogger(NumbersSync.class);
    /** A trunk that was registered for this long and drops raises a 122 alert; trunks that never register (the Teams SBC) never do. */
    static final Duration REGISTERED_FOR = Duration.ofMinutes(15);
    /** did_routing reads at most 10 edit pages a minute. */
    static final long ROUTING_SPACING_MS = 6000;
    static final int DIALPLAN_DETAILS_PER_RUN = 5;
    static final Duration DIALPLAN_DETAIL_AGE = Duration.ofHours(24);

    @Inject
    private ProviderStore providers;
    @Inject
    private NumbersOps ops;
    @Inject
    private NumbersStore store;
    @Inject
    private NumbersRouting routing;
    @Inject
    private HistoryService history;
    @Inject
    private SyncScheduler scheduler;
    @Autowired(required = false)
    private VoiceAlerts alerts;
    @Autowired(required = false)
    private NumbersIpnd ipnd;

    private static Supplier<Duration> every(ConfigKey<Integer> key) {
        return () -> {
            Integer s = key.value();
            return Duration.ofSeconds(s == null ? 0 : s);
        };
    }

    public void start() {
        Supplier<List<Long>> targets = providers::enabledIds;
        scheduler.register("registrations", targets, every(NumbersConfig.RegistrationsInterval), ctx -> registrations(ctx.target()));
        scheduler.register("trunks", targets, every(NumbersConfig.TrunksInterval), ctx -> trunks(ctx.target()));
        scheduler.register("dids", targets, every(NumbersConfig.DidsInterval), ctx -> dids(ctx.target()));
        scheduler.register("did_routing", targets, every(NumbersConfig.DidRoutingInterval), ctx -> didRouting(ctx.target()));
        scheduler.register("dialplans", targets, every(NumbersConfig.DialplansInterval), ctx -> dialplans(ctx.target()));
        scheduler.register("ipnd", targets, every(NumbersConfig.IpndInterval), ctx -> ipnd(ctx.target()));
        scheduler.register("callflows", targets, every(NumbersConfig.CallflowsInterval), ctx -> callflows(ctx.target()));
        scheduler.register("teams", targets, every(NumbersConfig.TeamsInterval), ctx -> teams(ctx.target()));
    }

    private CarrierNumbers numbers(long provider) {
        return ops.numbers(provider);
    }

    private static String csv(List<String> l) {
        return l == null || l.isEmpty() ? null : String.join(",", l);
    }

    private static boolean differs(String a, String b) {
        return !StringUtils.defaultString(a).equals(StringUtils.defaultString(b));
    }

    // ---------------------------------------------------------------- trunks

    void trunks(long provider) {
        List<CarrierTrunk> list = numbers(provider).listTrunks();
        Set<String> seen = new HashSet<>();
        for (CarrierTrunk c : list) {
            String carrierId = StringUtils.defaultIfBlank(c.carrierId, c.sipUser);
            seen.add(carrierId);
            TrunkRow cur = store.trunkByCarrier(provider, "sip", carrierId);
            if (cur == null) {
                TrunkRow n = new TrunkRow();
                n.providerId = provider;
                n.type = "sip";
                n.carrierId = carrierId;
                n.sipUser = c.sipUser;
                n.alias = c.alias;
                n.cid = c.callerId;
                n.subnets = csv(c.subnets);
                n.ipAuth = csv(c.ipAuth);
                n.channelLimit = c.channelLimit;
                n.geoip = csv(c.geoipAllow);
                n.state = "Active";
                TrunkRow row = store.insertTrunk(n);
                history.record("trunk", row.uuid, "VOICE.TRUNK.SEEN", "Trunk " + c.sipUser + " seen at the carrier (not assigned to a customer yet)", null);
                continue;
            }
            List<String> d = new ArrayList<>();
            change(d, "alias", cur.alias, c.alias);
            change(d, "caller ID", cur.cid, c.callerId);
            change(d, "subnets", cur.subnets, csv(c.subnets));
            change(d, "IP auth", cur.ipAuth, csv(c.ipAuth));
            change(d, "channels", cur.channelLimit == null ? null : String.valueOf(cur.channelLimit), c.channelLimit == null ? null : String.valueOf(c.channelLimit));
            if (d.isEmpty()) {
                store.touchTrunk(cur.id);
            } else {
                store.updateTrunk(cur.id, c.alias, c.callerId, csv(c.subnets), csv(c.ipAuth), c.channelLimit, cur.geoip, "Active", null);
                history.record("trunk", cur.uuid, "VOICE.TRUNK.SYNC", "Changed at the carrier: " + String.join("; ", d), null);
            }
        }
        for (TrunkRow row : store.trunks()) {
            if (row.providerId == provider && "sip".equals(row.type) && !seen.contains(row.carrierId) && store.missTrunk(row.id)) {
                history.record("trunk", row.uuid, "VOICE.TRUNK.GONE", "Trunk " + row.sipUser + " is no longer at the carrier", null);
            }
        }
    }

    private static void change(List<String> out, String what, String before, String after) {
        if (differs(before, after)) {
            out.add(what + " '" + StringUtils.defaultString(before) + "' -> '" + StringUtils.defaultString(after) + "'");
        }
    }

    // ---------------------------------------------------------------- registrations

    void registrations(long provider) {
        Map<String, TrunkRegistration> regs = numbers(provider).registrations();
        Instant now = Instant.now();
        for (TrunkRow t : store.trunks()) {
            if (t.providerId != provider || !"sip".equals(t.type)) {
                continue;
            }
            TrunkRegistration r = regs.get(t.sipUser);
            String state = r == null ? "unregistered" : (r.registered ? "registered" : "unregistered");
            boolean wasRegistered = "registered".equals(t.regState);
            Instant since = "registered".equals(state) ? (wasRegistered && t.regSince != null ? t.regSince : now) : null;
            store.setTrunkRegistration(t.id, state, r == null ? null : r.userAgent, now, since);
            if (!state.equals(t.regState) && !"unknown".equals(t.regState)) {
                history.record("trunk", t.uuid, "VOICE.TRUNK.REGISTRATION", "Registration " + t.regState + " -> " + state + (r == null || r.userAgent == null ? "" : " (" + r.userAgent + ")"), null);
            }
            if (alerts != null) {
                if (wasRegistered && "unregistered".equals(state) && t.regSince != null && Duration.between(t.regSince, now).compareTo(REGISTERED_FOR) >= 0) {
                    alerts.raiseOnTransition("voice.reg." + t.id, VoiceAlerts.State.FAULT, "Voice: SIP trunk " + t.sipUser + " dropped its registration",
                            "Trunk " + t.sipUser + (StringUtils.isBlank(t.alias) ? "" : " (" + t.alias + ")") + " was registered and is not any more.");
                } else if ("registered".equals(state) && !wasRegistered && t.regState != null && "unregistered".equals(t.regState) && t.regSince == null) {
                    alerts.raiseOnTransition("voice.reg." + t.id, VoiceAlerts.State.OK, "Voice: SIP trunk " + t.sipUser + " registered again", "Trunk " + t.sipUser + " is registered.");
                }
            }
        }
    }

    // ---------------------------------------------------------------- DIDs

    void dids(long provider) {
        List<CarrierDid> list = numbers(provider).listDids();
        Set<String> seen = new HashSet<>();
        for (CarrierDid c : list) {
            seen.add(c.number);
            DidRow cur = store.didByNumber(c.number);
            DidKinds k = DidKinds.of(c.number);
            DidRow row = store.upsertDid(provider, c.number, k.rangeSize, k.kind, c.alias, c.ipndLocationId, c.status, c.firstDestination);
            if (cur == null) {
                history.record("number", row.uuid, "VOICE.NUMBER.SEEN", "Number " + c.number + " seen at the carrier"
                        + ("api".equals(c.alias) ? " (alias api: a new number that is not routed yet)" : ""), null);
            } else {
                List<String> d = new ArrayList<>();
                change(d, "alias", cur.alias, c.alias);
                change(d, "status", cur.status, c.status);
                if (c.firstDestination != null) {
                    change(d, "first destination", cur.firstDestination, c.firstDestination);
                }
                if (!d.isEmpty()) {
                    history.record("number", row.uuid, "VOICE.NUMBER.SYNC", "Changed at the carrier: " + String.join("; ", d), null);
                }
            }
        }
        for (DidRow row : store.dids()) {
            if (row.providerId == provider && !seen.contains(row.number) && store.missDid(row.id)) {
                history.record("number", row.uuid, "VOICE.NUMBER.GONE", "Number " + row.number + " is no longer at the carrier", null);
            }
        }
    }

    /** One edit-page read per number, oldest cache first, at most 10 a minute, stopping quietly when the budget is short. */
    void didRouting(long provider) throws InterruptedException {
        List<DidRow> rows = new ArrayList<>(store.dids());
        rows.sort((a, b) -> {
            Instant x = a.destinationsRead == null ? Instant.EPOCH : a.destinationsRead;
            Instant y = b.destinationsRead == null ? Instant.EPOCH : b.destinationsRead;
            return x.compareTo(y);
        });
        for (DidRow d : rows) {
            if (d.providerId != provider) {
                continue;
            }
            try {
                routing.refresh(d, CallPriority.NIGHTLY);
            } catch (VoiceBudgetException e) {
                return;
            } catch (CloudRuntimeException e) {
                LOG.debug("did_routing: could not read {}: {}", d.number, e.getMessage());
            }
            Thread.sleep(ROUTING_SPACING_MS);
        }
    }

    // ---------------------------------------------------------------- dialplans, IPND, call flows

    void dialplans(long provider) {
        CarrierNumbers c = numbers(provider);
        List<CarrierDialplan> list = c instanceof OtwNumbers ? ((OtwNumbers) c).at(CallPriority.LIST).listDialplans() : c.listDialplans();
        Set<String> seen = new HashSet<>();
        for (CarrierDialplan p : list) {
            String id = String.valueOf(p.carrierId);
            seen.add(id);
            DialplanRow cur = store.dialplanByCarrier(provider, id);
            boolean active = p.status == null || !"inactive".equalsIgnoreCase(p.status.trim());
            DialplanRow row = store.upsertDialplan(provider, id, p.name, active);
            if (cur == null) {
                history.record("dialplan", row.uuid, "VOICE.DIALPLAN.SEEN", "Dialplan '" + p.name + "' seen at the carrier", null);
            } else if (differs(cur.name, p.name) || cur.active != active) {
                history.record("dialplan", row.uuid, "VOICE.DIALPLAN.SYNC", "Changed at the carrier: name '" + cur.name + "' -> '" + p.name + "', active " + cur.active + " -> " + active, null);
            }
        }
        for (DialplanRow row : store.dialplans()) {
            if (row.providerId == provider && !seen.contains(row.carrierId) && store.missDialplan(row.id)) {
                history.record("dialplan", row.uuid, "VOICE.DIALPLAN.GONE", "Dialplan '" + row.name + "' is no longer at the carrier", null);
            }
        }
        int fetched = 0;
        Instant now = Instant.now();
        CarrierNumbers detail = c instanceof OtwNumbers ? ((OtwNumbers) c).at(CallPriority.NIGHTLY) : c;
        for (DialplanRow row : store.dialplans()) {
            if (row.providerId != provider || fetched >= DIALPLAN_DETAILS_PER_RUN) {
                continue;
            }
            if (row.destinationsRead == null || Duration.between(row.destinationsRead, now).compareTo(DIALPLAN_DETAIL_AGE) > 0) {
                try {
                    CarrierDialplan p = detail.getDialplan(Long.parseLong(row.carrierId));
                    String json = NumbersJson.toJson(p.destinations);
                    if (row.destinationsJson != null && !row.destinationsJson.equals(json)) {
                        history.record("dialplan", row.uuid, "VOICE.DIALPLAN.SYNC", "Destinations changed at the carrier: " + NumbersJson.summary(p.destinations), null);
                    }
                    store.saveDialplanDestinations(row.id, json, NumbersRouting.editable(p));
                    fetched++;
                } catch (VoiceBudgetException e) {
                    return;
                }
            }
        }
    }

    /** Detail reads per ipnd run (two requests each): the first runs after an upgrade fill the 30 records in a few hours, not in one burst. */
    static final int IPND_DETAILS_PER_RUN = 10;
    static final long IPND_DETAIL_MAX_AGE_MS = 7L * 24 * 3600 * 1000;

    void ipnd(long provider) {
        List<CarrierIpndLocation> list = numbers(provider).listIpndLocations();
        Set<String> seen = new HashSet<>();
        List<IpndRow> stale = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (CarrierIpndLocation l : list) {
            seen.add(l.carrierId);
            IpndRow before = store.ipndByCarrier(l.carrierId);
            IpndRow row = store.upsertIpnd(provider, l.carrierId, l.name, l.formattedAddress, csv(l.missingFields));
            boolean changed = before == null || !java.util.Objects.equals(before.name, l.name) || !java.util.Objects.equals(before.address, l.formattedAddress);
            if (row != null && (changed || row.lastDetail == null || now - row.lastDetail.toEpochMilli() > IPND_DETAIL_MAX_AGE_MS)) {
                stale.add(row);
            }
        }
        int n = 0;
        for (IpndRow row : stale) {
            if (ipnd == null || n++ >= IPND_DETAILS_PER_RUN) {
                break;
            }
            try {
                ipnd.refreshDetail(row, CallPriority.LIST);
            } catch (RuntimeException e) {
                LOG.debug("IPND detail of {} not read: {}", row.carrierId, e.getMessage());
            }
        }
        for (IpndRow row : store.ipndLocations()) {
            if (row.providerId == provider && !seen.contains(row.carrierId)) {
                store.missIpnd(row.id);
            }
        }
    }

    void callflows(long provider) {
        List<CarrierCallFlow> list = numbers(provider).listCallFlows();
        Set<String> seen = new HashSet<>();
        for (CarrierCallFlow f : list) {
            seen.add(f.carrierId);
            store.upsertCallFlow(provider, f.carrierId, f.name, csv(f.assignedNumbers), f.activeVersion);
        }
        for (CallFlowRow row : store.callFlows()) {
            if (row.providerId == provider && !seen.contains(row.carrierId)) {
                store.missCallFlow(row.id);
            }
        }
    }

    // ---------------------------------------------------------------- Teams

    void teams(long provider) {
        CarrierTeams t = ops.teams(provider);
        teamsOf(provider, "teams_dr", t.directRouting());
        teamsOf(provider, "teams_oc", t.operatorConnect());
    }

    private void teamsOf(long provider, String type, List<CarrierTeamsProduct> products) {
        Set<String> seen = new HashSet<>();
        for (CarrierTeamsProduct p : products) {
            seen.add(p.carrierId);
            String state = NumbersOps.teamsState(p.state);
            TrunkRow cur = store.trunkByCarrier(provider, type, p.carrierId);
            if (cur == null) {
                if ("Removed".equals(state)) {
                    continue;
                }
                TrunkRow n = new TrunkRow();
                n.providerId = provider;
                n.type = type;
                n.carrierId = p.carrierId;
                n.teamsDomain = p.domain;
                n.channelLimit = p.channels;
                n.state = state;
                if ("teams_dr".equals(type)) {
                    n.parentSipUser = p.tenant;
                } else {
                    n.teamsTenant = p.tenant;
                }
                TrunkRow row = store.insertTrunk(n);
                history.record("trunk", row.uuid, "VOICE.TEAMS.SEEN", "Teams product " + p.carrierId + " seen at the carrier (" + p.state + ")", null);
                continue;
            }
            if ("Removed".equals(state)) {
                store.removeTrunk(cur.id);
                history.record("trunk", cur.uuid, "VOICE.TEAMS.GONE", "Teams product " + p.carrierId + " is " + p.state + " at the carrier", null);
                continue;
            }
            List<String> d = new ArrayList<>();
            change(d, "state", cur.state, state);
            change(d, "channels", cur.channelLimit == null ? null : String.valueOf(cur.channelLimit), p.channels == null ? null : String.valueOf(p.channels));
            change(d, "domain", cur.teamsDomain, p.domain);
            if (d.isEmpty()) {
                store.touchTrunk(cur.id);
            } else {
                store.updateTrunk(cur.id, cur.alias, cur.cid, cur.subnets, cur.ipAuth, p.channels, cur.geoip, state, p.domain);
                history.record("trunk", cur.uuid, "VOICE.TEAMS.SYNC", "Changed at the carrier: " + String.join("; ", d), null);
            }
        }
        for (TrunkRow row : store.trunks()) {
            if (row.providerId == provider && type.equals(row.type) && !seen.contains(row.carrierId) && store.missTrunk(row.id)) {
                history.record("trunk", row.uuid, "VOICE.TEAMS.GONE", "Teams product " + row.carrierId + " is no longer at the carrier", null);
            }
        }
    }
}
