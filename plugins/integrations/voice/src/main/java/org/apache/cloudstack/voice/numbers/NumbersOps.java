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
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierTeams;
import org.apache.cloudstack.voice.carrier.CarrierTeamsProduct;
import org.apache.cloudstack.voice.carrier.CarrierTrunk;
import org.apache.cloudstack.voice.carrier.CreatedTrunk;
import org.apache.cloudstack.voice.carrier.TrunkChange;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.carrier.VoiceProvider;
import org.apache.cloudstack.voice.carrier.otw.OtwDriver;
import org.apache.cloudstack.voice.carrier.otw.OtwNumbers;
import org.apache.cloudstack.voice.core.ProviderStore;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceServices;
import org.apache.cloudstack.voice.numbers.NumbersStore.DialplanRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.DidRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.IpndRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.TrunkRow;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.LimitType;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.TrunkCreated;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.TrunkSpec;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * The numbers lane's operations (DESIGN 5.2, 7.3, 8): every vendor write goes through {@link #write}, which runs the {@code WriteGuard} (off refuses,
 * dryrun records only, live sends and enforces the lab allowlist), records a {@code voice_job}, and turns every failure into a user-visible
 * refusal. The caller (the API manager) has already done the role checks; the rules that depend on data (ownership, destinations, limits) are
 * applied here, in code, before anything is sent.
 *
 * <p>Passwords: this class never stores one. {@link #createTrunk}, {@link #rotate} and {@link #fetchPassword} hand the value back in memory;
 * the job request, job result, History and log lines never contain it.</p>
 *
 * <p>Commands are synchronous, not async jobs: an asynchronous CloudStack job stores its result, and the result of these three paths is a
 * password (D14: never stored). The {@code voice_job} row still records every write, and its History is the audit trail.</p>
 */
public class NumbersOps {
    private static final Logger LOG = LogManager.getLogger(NumbersOps.class);
    /** A detail view reads a number's destinations live when the cache is older than this (DESIGN 5.2). */
    public static final Duration DETAIL_MAX_AGE = Duration.ofMinutes(5);
    static final int TEAMS_MAX_CHANNELS = 50;

    @Inject
    private ProviderStore providers;
    @Inject
    private WriteGuard guard;
    @Inject
    private JobService jobs;
    @Inject
    private HistoryService history;
    @Inject
    private AssignmentService assignments;
    @Inject
    private LimitService limits;
    @Inject
    private VoiceServices services;
    @Inject
    private NumbersStore store;
    @Autowired(required = false)
    private List<VoiceCarrierDriver> drivers;

    /** The outcome of a write: {@code dryRun} means nothing was sent. */
    public static final class Result<T> {
        public final boolean dryRun;
        public final T value;
        public final String message;

        Result(boolean dryRun, T value, String message) {
            this.dryRun = dryRun;
            this.value = value;
            this.message = message;
        }
    }

    static final String DRY_RUN_MESSAGE = "Dry run: voice.numbers.mode is dryrun, so nothing was sent to the carrier. The request is recorded in the Jobs tab.";

    // ---------------------------------------------------------------- errors

    static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    // ---------------------------------------------------------------- providers and carrier facets

    /** The provider a new object goes to: the named one, else the only enabled provider. */
    public long defaultProvider(String providerUuid) {
        if (StringUtils.isNotBlank(providerUuid)) {
            ProviderStore.Provider p = providers.find(providerUuid);
            if (p == null) {
                throw refuse("Voice provider not found");
            }
            return p.id;
        }
        List<Long> ids = providers.enabledIds();
        if (ids.isEmpty()) {
            throw refuse("No Voice carrier provider is enabled; add one in Voice > Settings");
        }
        if (ids.size() > 1) {
            throw refuse("More than one Voice provider is enabled; name the provider (providerid)");
        }
        return ids.get(0);
    }

    private VoiceCarrierDriver driver(VoiceProvider p) {
        for (VoiceCarrierDriver d : drivers == null ? new ArrayList<VoiceCarrierDriver>() : drivers) {
            if (d.type().equals(p.type)) {
                return d;
            }
        }
        throw refuse("No carrier driver for provider type " + p.type);
    }

    private VoiceProvider provider(long id) {
        VoiceProvider p = providers.load(id);
        if (p == null) {
            throw refuse("Voice provider not found");
        }
        return p;
    }

    public CarrierNumbers numbers(long providerId) {
        VoiceProvider p = provider(providerId);
        return driver(p).numbers(p);
    }

    /** The same facet with its reads at user priority: a read made on behalf of a user action must not wait behind the pollers. */
    static CarrierNumbers asUser(CarrierNumbers c) {
        return c instanceof OtwNumbers ? ((OtwNumbers) c).at(CallPriority.USER_READ) : c;
    }

    public CarrierTeams teams(long providerId) {
        VoiceProvider p = provider(providerId);
        return driver(p).teams(p);
    }

    // ---------------------------------------------------------------- the write template

    /** What a write is about, for the guard, the job and History. */
    static final class Write {
        final String resourceType;
        final String resourceUuid;
        final String kind;
        final List<String> keys;
        final String request;
        final Long userId;

        Write(String resourceType, String resourceUuid, String kind, List<String> keys, String request, Long userId) {
            this.resourceType = resourceType;
            this.resourceUuid = resourceUuid;
            this.kind = kind;
            this.keys = keys;
            this.request = request;
            this.userId = userId;
        }
    }

    /**
     * Guard, job, run, finish. {@code action} receives the job uuid so it can add steps. A failure ends the job {@code Failed} with the message and
     * reaches the caller as a user-visible refusal; the carrier is never retried here.
     */
    <T> Result<T> write(Write w, Function<String, T> action) {
        WriteGuard.Verdict v = guard.check(Area.NUMBERS, w.keys);
        String job = jobs.start(w.resourceType, w.resourceUuid, w.kind, v == WriteGuard.Verdict.SEND ? Mode.LIVE : Mode.DRYRUN, w.request, w.userId);
        if (v == WriteGuard.Verdict.RECORD_ONLY) {
            jobs.step(job, "dry run", "skipped");
            jobs.finish(job, JobState.COMPLETED, "dry run: nothing sent", null);
            history.record(w.resourceType, w.resourceUuid, "VOICE.DRYRUN", "Dry run " + w.kind + ": " + w.request, w.userId);
            return new Result<>(true, null, DRY_RUN_MESSAGE);
        }
        try {
            T value = action.apply(job);
            jobs.finish(job, JobState.COMPLETED, "ok", null);
            return new Result<>(false, value, null);
        } catch (ServerApiException e) {
            jobs.finish(job, JobState.FAILED, null, e.getDescription());
            throw e;
        } catch (IllegalArgumentException e) {
            jobs.finish(job, JobState.FAILED, null, e.getMessage());
            throw refuse(e.getMessage());
        } catch (CloudRuntimeException | UnsupportedOperationException e) {
            LOG.warn("Voice numbers write {} failed: {}", w.kind, e.getMessage());
            jobs.finish(job, JobState.FAILED, null, e.getMessage());
            throw refuse(e.getMessage());
        } catch (RuntimeException e) {
            LOG.error("Voice numbers write {} failed unexpectedly", w.kind, e);
            jobs.finish(job, JobState.FAILED, null, "unexpected error: " + e.getClass().getSimpleName());
            throw e;
        }
    }

    private static String list(Collection<String> c) {
        return c == null ? "" : String.join(",", c);
    }

    // ---------------------------------------------------------------- ownership

    public Long domainOfTrunk(TrunkRow t) {
        return assignments.resolve(SubjectType.TRUNK, t.key(), Instant.now());
    }

    public Long domainOfDid(DidRow d) {
        return assignments.resolve(SubjectType.DID, d.number, Instant.now());
    }

    public Long domainOfDialplan(DialplanRow d) {
        return assignments.resolve(SubjectType.DIALPLAN, d.carrierId, Instant.now());
    }

    public Long domainOfIpnd(IpndRow l) {
        return assignments.resolve(SubjectType.IPND_LOCATION, l.carrierId, Instant.now());
    }

    static boolean same(Long a, Long b) {
        return a != null && a.equals(b);
    }

    // ---------------------------------------------------------------- offerings

    private void checkOffering(long offeringId, String trunkType, long domainId) {
        if (!services.hasOfferings() || !VoiceDb.tableExists("voice_offering")) {
            throw refuse("Voice offerings are not installed in this build, so a trunk cannot be created from one");
        }
        VoiceDb.Row o = VoiceDb.queryOne("SELECT trunk_type, state FROM cloud.voice_offering WHERE id = ? AND removed IS NULL", offeringId);
        if (o == null) {
            throw refuse("The offering was not found");
        }
        if (!trunkType.equals(o.str("trunk_type"))) {
            throw refuse("This offering is for " + o.str("trunk_type") + " trunks, not " + trunkType);
        }
        if (!"active".equals(o.str("state"))) {
            throw refuse("The offering is not active");
        }
        if (VoiceDb.tableExists("voice_offering_domain")) {
            VoiceDb.Row restricted = VoiceDb.queryOne("SELECT 1 AS x FROM cloud.voice_offering_domain WHERE offering_id = ? LIMIT 1", offeringId);
            if (restricted != null && assignments != null) {
                VoiceDb.Row allowed = VoiceDb.queryOne("SELECT 1 AS x FROM cloud.voice_offering_domain od JOIN cloud.domain dm ON dm.id = od.domain_id JOIN cloud.domain me ON me.id = ? "
                        + "WHERE od.offering_id = ? AND me.path LIKE CONCAT(dm.path, '%') LIMIT 1", domainId, offeringId);
                if (allowed == null) {
                    throw refuse("This offering is not available to the customer's domain");
                }
            }
        }
    }

    // ---------------------------------------------------------------- trunk create

    private static TrunkChange changeOf(TrunkSpec s) {
        TrunkChange c = new TrunkChange();
        c.alias = s.alias;
        c.callerId = s.callerId;
        c.subnets = s.subnets;
        c.ipAuth = s.ipAuth;
        c.geoipAllow = s.geoipAllow == null || s.geoipAllow.isEmpty() ? null : s.geoipAllow;
        c.channelLimit = s.channels;
        return c;
    }

    private static void validateChange(TrunkChange c) {
        if (c.alias != null && c.alias.length() > 128) {
            throw refuse("The alias is too long (128 characters at most)");
        }
        if (c.callerId != null && !c.callerId.isEmpty() && !c.callerId.matches("^[0-9+]{3,20}$")) {
            throw refuse("The caller ID must be a phone number");
        }
        if (c.channelLimit != null && (c.channelLimit < 0 || c.channelLimit > 10000)) {
            throw refuse("The channel limit must be between 0 and 10000");
        }
        try {
            if (c.subnets != null) {
                for (String s : c.subnets) {
                    OtwDriver.cidr(s);
                }
            }
            if (c.ipAuth != null) {
                for (String s : c.ipAuth) {
                    OtwDriver.cidr(s);
                }
            }
        } catch (IllegalArgumentException e) {
            throw refuse(e.getMessage());
        }
        if (c.geoipAllow != null) {
            for (String g : c.geoipAllow) {
                if (!g.matches("^[A-Za-z]{2}$")) {
                    throw refuse("Geo-IP entries are two-letter country codes");
                }
            }
        }
    }

    private static String csv(List<String> l) {
        return l == null || l.isEmpty() ? null : String.join(",", l);
    }

    private static TrunkRow rowOf(long providerId, String uuid, CarrierTrunk t) {
        TrunkRow r = new TrunkRow();
        r.uuid = uuid;
        r.providerId = providerId;
        r.type = "sip";
        r.carrierId = StringUtils.defaultIfBlank(t.carrierId, t.sipUser);
        r.sipUser = t.sipUser;
        r.alias = t.alias;
        r.cid = t.callerId;
        r.subnets = csv(t.subnets);
        r.ipAuth = csv(t.ipAuth);
        r.channelLimit = t.channelLimit;
        r.geoip = csv(t.geoipAllow);
        r.state = "Active";
        return r;
    }

    static TrunkRef ref(TrunkRow t, Long domainId) {
        TrunkRef r = new TrunkRef();
        r.id = t.id;
        r.uuid = t.uuid;
        r.providerId = t.providerId;
        r.type = t.type;
        r.carrierId = t.carrierId;
        r.sipUser = t.sipUser;
        r.alias = t.alias;
        r.domainId = domainId;
        return r;
    }

    /** Creates a SIP trunk from an offering (DESIGN 8.3): limit checks, one write, then ownership and the dated offering row. */
    public Result<TrunkCreated> createTrunk(TrunkSpec spec) {
        if (!"sip".equals(spec.type)) {
            throw refuse("Use the Teams commands to create a Teams trunk");
        }
        TrunkChange change = changeOf(spec);
        validateChange(change);
        long provider = spec.providerId != 0 ? spec.providerId : defaultProvider(null);
        checkOffering(spec.offeringId, "sip", spec.domainId);
        if (spec.channels != null && spec.channels > 0) {
            limits.check(spec.domainId, LimitType.CHANNELS, spec.channels);
        }
        return limits.checkedCreate(spec.domainId, LimitType.TRUNKS, 1, () -> doCreateTrunk(spec, provider, change));
    }

    private Result<TrunkCreated> doCreateTrunk(TrunkSpec spec, long provider, TrunkChange change) {
        String uuid = UUID.randomUUID().toString();
        Write w = new Write("trunk", uuid, "trunk.create", java.util.Collections.singletonList("trunk:new"),
                "alias=" + spec.alias + " callerid=" + spec.callerId + " subnets=" + list(spec.subnets) + " ipauth=" + list(spec.ipAuth) + " channels=" + spec.channels
                        + " offering=" + spec.offeringId + " domain=" + spec.domainId, spec.actorUserId);
        return write(w, job -> {
            CreatedTrunk created = numbers(provider).addTrunk(change);
            jobs.step(job, "trunk created at the carrier", "ok");
            jobs.vendorRef(job, created.trunk.sipUser);
            TrunkRow row;
            try {
                row = store.insertTrunk(rowOf(provider, uuid, created.trunk));
                Instant now = Instant.now();
                assignments.assign(SubjectType.TRUNK, null, row.key(), spec.domainId, false, now, spec.actorUserId);
                services.offerings().startTrunkOffering(row.id, spec.offeringId, now, spec.actorUserId);
            } catch (RuntimeException e) {
                throw refuse("The trunk was created at the carrier (SIP user " + created.trunk.sipUser + ") but could not be assigned: " + e.getMessage()
                        + ". Assign it and set its offering by hand; an administrator can reveal its password.");
            }
            history.record("trunk", row.uuid, "VOICE.TRUNK.CREATE", "Trunk " + row.sipUser + " created from offering " + spec.offeringId + " for domain " + spec.domainId
                    + (StringUtils.isBlank(row.alias) ? "" : " (" + row.alias + ")"), spec.actorUserId);
            return new TrunkCreated(ref(row, spec.domainId), created.password());
        });
    }

    // ---------------------------------------------------------------- trunk edit, rotate, reveal, delete

    /** The caller has applied E[trunk.edit]; this validates, checks the channel limit, writes and re-reads. */
    public Result<TrunkRow> updateTrunk(TrunkRow t, TrunkChange change, Long actor) {
        if (!"sip".equals(t.type)) {
            throw refuse("Only SIP trunks have these settings; use the Teams commands for a Teams product");
        }
        validateChange(change);
        Long domain = domainOfTrunk(t);
        if (change.channelLimit != null && domain != null) {
            int delta = change.channelLimit - (t.channelLimit == null ? 0 : t.channelLimit);
            if (delta > 0) {
                limits.check(domain, LimitType.CHANNELS, delta);
            }
        }
        Write w = new Write("trunk", t.uuid, "trunk.update", java.util.Collections.singletonList("trunk:" + t.sipUser),
                "alias=" + change.alias + " callerid=" + change.callerId + " subnets=" + list(change.subnets) + " ipauth=" + list(change.ipAuth) + " channels=" + change.channelLimit
                        + " geoip=" + list(change.geoipAllow), actor);
        return write(w, job -> {
            CarrierNumbers c = numbers(t.providerId);
            c.editTrunk(t.sipUser, change);
            jobs.step(job, "trunk edited", "ok");
            CarrierTrunk after = null;
            for (CarrierTrunk x : asUser(c).listTrunks()) {
                if (t.sipUser.equals(x.sipUser)) {
                    after = x;
                }
            }
            if (after == null) {
                throw refuse("The trunk edit was sent but the trunk is not in the carrier list on re-read; run the trunks sync and check the portal");
            }
            TrunkRow updated = syncTrunkRow(t, after, "VOICE.TRUNK.UPDATE", actor);
            return updated;
        });
    }

    /** Writes the carrier's values into the row and records one History line naming what changed. Returns the stored row. */
    TrunkRow syncTrunkRow(TrunkRow t, CarrierTrunk after, String eventType, Long actor) {
        List<String> diff = new ArrayList<>();
        diff(diff, "alias", t.alias, after.alias);
        diff(diff, "caller ID", t.cid, after.callerId);
        diff(diff, "subnets", t.subnets, csv(after.subnets));
        diff(diff, "IP auth", t.ipAuth, csv(after.ipAuth));
        diff(diff, "channels", t.channelLimit == null ? null : String.valueOf(t.channelLimit), after.channelLimit == null ? null : String.valueOf(after.channelLimit));
        store.updateTrunk(t.id, after.alias, after.callerId, csv(after.subnets), csv(after.ipAuth), after.channelLimit, t.geoip, null, null);
        if (!diff.isEmpty() || eventType.equals("VOICE.TRUNK.UPDATE")) {
            history.record("trunk", t.uuid, eventType, diff.isEmpty() ? "Trunk saved (no value changed)" : String.join("; ", diff), actor);
        }
        return store.trunkById(t.id);
    }

    private static void diff(List<String> out, String what, String before, String after) {
        String b = StringUtils.defaultString(before);
        String a = StringUtils.defaultString(after);
        if (!b.equals(a)) {
            out.add(what + ": '" + b + "' -> '" + a + "'");
        }
    }

    /** Generates and returns a new SIP password (E[trunk.credentials]). The value is in the result only; History says it was rotated. */
    public Result<String> rotate(TrunkRow t, Long actor) {
        requireSip(t);
        Write w = new Write("trunk", t.uuid, "trunk.rotate", java.util.Collections.singletonList("trunk:" + t.sipUser), "rotate the SIP password of " + t.sipUser, actor);
        return write(w, job -> {
            String pw = numbers(t.providerId).rotateTrunkPassword(t.sipUser);
            jobs.step(job, "password rotated", "ok");
            history.record("trunk", t.uuid, "VOICE.TRUNK.ROTATE", "SIP password rotated", actor);
            return pw;
        });
    }

    /** A live read of the current password (1 request, never stored). The caller records the reveal event and History row. */
    public String fetchPassword(TrunkRow t) {
        requireSip(t);
        try {
            return numbers(t.providerId).readTrunkPassword(t.sipUser);
        } catch (CloudRuntimeException e) {
            throw refuse(e.getMessage());
        }
    }

    private static void requireSip(TrunkRow t) {
        if (!"sip".equals(t.type)) {
            throw refuse("A Teams product has no SIP password");
        }
    }

    public Result<Boolean> deleteTrunk(TrunkRow t, Long actor) {
        if (!"sip".equals(t.type)) {
            throw refuse("Use the Teams commands to cancel a Teams product");
        }
        Write w = new Write("trunk", t.uuid, "trunk.delete", java.util.Collections.singletonList("trunk:" + t.sipUser), "delete trunk " + t.sipUser, actor);
        return write(w, job -> {
            numbers(t.providerId).deleteTrunk(t.sipUser);
            jobs.step(job, "trunk deleted at the carrier", "ok");
            endTrunk(t, actor, "Trunk " + t.sipUser + " deleted");
            return true;
        });
    }

    /** Removes the row, ends the ownership window and ends the offering row (the rating lane's table has no SPI call for it). */
    private void endTrunk(TrunkRow t, Long actor, String why) {
        Instant now = Instant.now();
        store.removeTrunk(t.id);
        assignments.end(SubjectType.TRUNK, null, t.key(), now, actor);
        if (VoiceDb.tableExists("voice_trunk_offering")) {
            VoiceDb.update("UPDATE cloud.voice_trunk_offering SET valid_to = ? WHERE trunk_id = ? AND valid_to IS NULL", now, t.id);
        }
        history.record("trunk", t.uuid, "VOICE.TRUNK.DELETE", why, actor);
    }

    // ---------------------------------------------------------------- Teams

    static String teamsState(String s) {
        String v = s == null ? "" : s.toLowerCase(java.util.Locale.ROOT);
        if (v.contains("pre")) {
            return "PreActive";
        }
        return v.contains("decommission") || v.contains("cancel") ? "Removed" : "Active";
    }

    private TrunkRow teamsRow(long provider, String uuid, String type, CarrierTeamsProduct p) {
        TrunkRow r = new TrunkRow();
        r.uuid = uuid;
        r.providerId = provider;
        r.type = type;
        r.carrierId = p.carrierId;
        r.teamsDomain = p.domain;
        r.channelLimit = p.channels;
        r.state = teamsState(p.state);
        if ("teams_dr".equals(type)) {
            r.parentSipUser = p.tenant;
        } else {
            r.teamsTenant = p.tenant;
        }
        return r;
    }

    /** Teams Direct Routing is a trunk of type {@code teams_dr} on one of the domain's SIP trunks (billable; the caller is an administrator). */
    public Result<TrunkRow> addTeamsDr(long domainId, long offeringId, String sipTrunk, int channels, String alias, Long actor) {
        if (channels < 1 || channels > TEAMS_MAX_CHANNELS) {
            throw refuse("Teams Direct Routing channels must be 1 to " + TEAMS_MAX_CHANNELS);
        }
        TrunkRow parent = store.trunkBySipUser(sipTrunk);
        if (parent == null || !"sip".equals(parent.type)) {
            throw refuse("SIP trunk " + sipTrunk + " was not found");
        }
        if (!same(domainOfTrunk(parent), domainId)) {
            throw refuse("SIP trunk " + sipTrunk + " does not belong to this domain");
        }
        checkOffering(offeringId, "teams_dr", domainId);
        long provider = parent.providerId;
        limits.check(domainId, LimitType.CHANNELS, channels);
        return limits.checkedCreate(domainId, LimitType.TRUNKS, 1, () -> {
            String uuid = UUID.randomUUID().toString();
            Write w = new Write("trunk", uuid, "teams.dr.add", java.util.Collections.singletonList("teams:new"),
                    "Teams Direct Routing on " + sipTrunk + ", channels " + channels + ", offering " + offeringId + ", domain " + domainId, actor);
            return write(w, job -> {
                CarrierTeamsProduct p = teams(provider).addDirectRouting(sipTrunk, channels);
                jobs.step(job, "product created at the carrier", "ok");
                jobs.vendorRef(job, p.carrierId);
                p.tenant = sipTrunk;
                TrunkRow row = store.insertTrunk(teamsRow(provider, uuid, "teams_dr", p));
                assignTeams(row, domainId, offeringId, actor, "Teams Direct Routing product " + p.carrierId + " added on trunk " + sipTrunk + " (" + channels + " channels)"
                        + (StringUtils.isBlank(alias) ? "" : ", " + alias));
                return store.trunkById(row.id);
            });
        });
    }

    /** Operator Connect is a trunk of type {@code teams_oc}: the tenant consents in Teams first, then the tenant domain is added (billable per user at the carrier). */
    public Result<TrunkRow> addTeamsOc(long domainId, long offeringId, String tenant, Long actor) {
        if (StringUtils.isBlank(tenant) || !tenant.matches("^[A-Za-z0-9.-]{3,255}$")) {
            throw refuse("Enter the Microsoft tenant domain, for example contoso.onmicrosoft.com");
        }
        checkOffering(offeringId, "teams_oc", domainId);
        long provider = defaultProvider(null);
        return limits.checkedCreate(domainId, LimitType.TRUNKS, 1, () -> {
            String uuid = UUID.randomUUID().toString();
            Write w = new Write("trunk", uuid, "teams.oc.add", java.util.Collections.singletonList("teams:new"),
                    "Operator Connect tenant " + tenant + ", offering " + offeringId + ", domain " + domainId, actor);
            return write(w, job -> {
                CarrierTeamsProduct p = teams(provider).addOperatorConnect(tenant);
                jobs.step(job, "tenant added at the carrier", "ok");
                jobs.vendorRef(job, p.carrierId);
                p.tenant = tenant;
                TrunkRow row = store.insertTrunk(teamsRow(provider, uuid, "teams_oc", p));
                assignTeams(row, domainId, offeringId, actor, "Operator Connect tenant " + tenant + " added");
                return store.trunkById(row.id);
            });
        });
    }

    /** Changes the channels of a Direct Routing product (billable); the channel limit is checked for an increase. */
    public Result<TrunkRow> updateTeamsChannels(TrunkRow t, int channels, Long actor) {
        if (!"teams_dr".equals(t.type)) {
            throw refuse("Only a Teams Direct Routing product has channels");
        }
        if (channels < 1 || channels > TEAMS_MAX_CHANNELS) {
            throw refuse("Teams Direct Routing channels must be 1 to " + TEAMS_MAX_CHANNELS);
        }
        Long domain = domainOfTrunk(t);
        int delta = channels - (t.channelLimit == null ? 0 : t.channelLimit);
        if (delta > 0 && domain != null) {
            limits.check(domain, LimitType.CHANNELS, delta);
        }
        Write w = new Write("trunk", t.uuid, "teams.dr.channels", java.util.Collections.singletonList("teams:" + t.carrierId),
                "channels " + t.channelLimit + " -> " + channels, actor);
        return write(w, job -> {
            teams(t.providerId).updateChannels(t.carrierId, channels);
            jobs.step(job, "channels updated", "ok");
            store.updateTrunk(t.id, t.alias, t.cid, t.subnets, t.ipAuth, channels, t.geoip, null, null);
            history.record("trunk", t.uuid, "VOICE.TEAMS.DR.CHANNELS", "Channels " + t.channelLimit + " -> " + channels, actor);
            return store.trunkById(t.id);
        });
    }

    /** Immediate and irreversible (a new product is needed to re-enable). */
    public Result<Boolean> cancelTeamsDr(TrunkRow t, Long actor) {
        if (!"teams_dr".equals(t.type)) {
            throw refuse("Only a Teams Direct Routing product can be cancelled here");
        }
        Write w = new Write("trunk", t.uuid, "teams.dr.cancel", java.util.Collections.singletonList("teams:" + t.carrierId), "cancel Teams Direct Routing " + t.carrierId, actor);
        return write(w, job -> {
            teams(t.providerId).cancelDirectRouting(t.carrierId);
            jobs.step(job, "product cancelled at the carrier", "ok");
            endTrunk(t, actor, "Teams Direct Routing product " + t.carrierId + " cancelled");
            return true;
        });
    }

    private void assignTeams(TrunkRow row, long domainId, long offeringId, Long actor, String what) {
        try {
            Instant now = Instant.now();
            assignments.assign(SubjectType.TRUNK, null, row.key(), domainId, false, now, actor);
            services.offerings().startTrunkOffering(row.id, offeringId, now, actor);
        } catch (RuntimeException e) {
            throw refuse("The Teams product exists at the carrier (" + row.carrierId + ") but could not be assigned: " + e.getMessage() + ". Assign it and set its offering by hand.");
        }
        history.record("trunk", row.uuid, "VOICE.TEAMS.ADD", what, actor);
    }
}
