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
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import javax.inject.Inject;

import org.apache.cloudstack.voice.carrier.CarrierDialplan;
import org.apache.cloudstack.voice.carrier.CarrierDidDetail;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.otw.OtwDriver;
import org.apache.cloudstack.voice.carrier.otw.OtwNumbers;
import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.numbers.NumbersOps.Result;
import org.apache.cloudstack.voice.numbers.NumbersOps.Write;
import org.apache.cloudstack.voice.numbers.NumbersStore.DialplanRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.DidRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.IpndRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.TrunkRow;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.commons.lang3.StringUtils;

/**
 * DIDs, their destinations, dialplans and call-flow routing (DESIGN 5.2, 8.2). The portal rules that matter here:
 * <ul>
 * <li>a DID write re-sends the current IPND location (done in {@code OtwDriver.didSubmit}); every routing write re-reads the number and records a
 * History line if the location differs afterwards;</li>
 * <li>assigning a DID to a dialplan replaces all its other destinations: the previous routing goes to History and the cache is rewritten;</li>
 * <li>a customer routes only to destinations of their own domain, in an enabled class, and to PSTN numbers in a whitelisted country (D16).</li>
 * </ul>
 */
public class NumbersRouting {
    @Inject
    private NumbersOps ops;
    @Inject
    private NumbersStore store;
    @Inject
    private AssignmentService assignments;
    @Inject
    private JobService jobs;
    @Inject
    private HistoryService history;

    // ---------------------------------------------------------------- rule context

    /** The destination rules for a subject of {@code domainId}: the domain's switches and its own trunks, dialplans and call flows. */
    public DestinationRules.Context context(Long domainId, boolean admin) {
        DestinationRules.Context c = new DestinationRules.Context();
        c.admin = admin;
        if (domainId != null) {
            Set<String> classes = new LinkedHashSet<>();
            for (String s : CallingCodes.parseList(StringUtils.defaultString(VoiceConfig.SelfServiceDestinations.valueIn(domainId)))) {
                classes.add(s.toLowerCase(java.util.Locale.ROOT));
            }
            c.allowedClasses = classes;
            c.allowedCountries = CallingCodes.parseList(StringUtils.defaultString(VoiceConfig.SelfServicePstnCountries.valueIn(domainId)));
        }
        final Long domain = domainId;
        c.ownTrunk = sip -> {
            TrunkRow t = store.trunkBySipUser(sip);
            return t != null && "sip".equals(t.type) && NumbersOps.same(ops.domainOfTrunk(t), domain);
        };
        c.ownDialplan = id -> {
            DialplanRow d = store.dialplanByCarrierId(id);
            return d != null && NumbersOps.same(ops.domainOfDialplan(d), domain);
        };
        c.ownCallflow = id -> NumbersOps.same(assignments.resolve(SubjectType.CALLFLOW, id, Instant.now()), domain);
        return c;
    }

    // ---------------------------------------------------------------- reading a number's destinations

    private static CarrierNumbers at(CarrierNumbers n, CallPriority prio) {
        return n instanceof OtwNumbers ? ((OtwNumbers) n).at(prio) : n;
    }

    /** True when the cached destinations are missing or older than {@link NumbersOps#DETAIL_MAX_AGE}. */
    public static boolean stale(DidRow d, Instant now) {
        return d.destinationsRead == null || Duration.between(d.destinationsRead, now).compareTo(NumbersOps.DETAIL_MAX_AGE) > 0;
    }

    /** One page read of the number's edit form into the cache; failures keep the previous cache (DESIGN 3.1). Returns the row as stored afterwards. */
    public DidRow refresh(DidRow d, CallPriority prio) {
        CarrierDidDetail det = at(ops.numbers(d.providerId), prio).getDid(d.number);
        cache(d, det);
        return store.didByUuid(d.uuid);
    }

    /** Writes a read destination list into the cache, the IPND id and the dated rating trunk. */
    void cache(DidRow d, CarrierDidDetail det) {
        String first = det.destinations.isEmpty() ? null : OtwDriver.targetOf(det.destinations.get(0));
        store.saveDestinations(d.id, NumbersJson.toJson(det.destinations), first);
        if (det.alias != null && !det.alias.equals(d.alias)) {
            store.setDidAlias(d.id, det.alias);
        }
        if (det.ipndLocation != null && !det.ipndLocation.equals(d.ipndLocationId)) {
            store.setDidIpnd(d.id, det.ipndLocation);
        }
        updateRatingTrunk(d, det.destinations);
    }

    /** The trunk of the first SIP trunk destination, when that trunk belongs to the DID's domain, else none (DESIGN 1.3 {@code voice_did_trunk}). */
    void updateRatingTrunk(DidRow d, List<Destination> destinations) {
        Long trunkId = null;
        Long domain = ops.domainOfDid(d);
        for (Destination x : destinations) {
            if (x.type == Destination.Type.TRUNK) {
                TrunkRow t = store.trunkBySipUser(x.target);
                if (t != null && domain != null && NumbersOps.same(ops.domainOfTrunk(t), domain)) {
                    trunkId = t.id;
                }
                break;
            }
        }
        store.setDidTrunk(d.id, trunkId);
    }

    // ---------------------------------------------------------------- routing

    /** The destination editor's save (rule E): validate, send the whole ordered list, re-read, record before and after in History. */
    public Result<DidRow> route(DidRow d, List<Destination> list, DestinationRules.Context ctx, Long actor) {
        DestinationRules.validate(list, ctx);
        Write w = new Write("number", d.uuid, "number.route", Collections.singletonList("did:" + d.number), "destinations: " + NumbersJson.summary(list), actor);
        return ops.write(w, job -> {
            CarrierNumbers c = ops.numbers(d.providerId);
            CarrierDidDetail before = c.getDid(d.number);
            c.routeDid(d.number, list, null, null);
            jobs.step(job, "routing posted", "ok");
            CarrierDidDetail after = c.getDid(d.number);
            cache(d, after);
            history.record("number", d.uuid, "VOICE.NUMBER.ROUTE", "Routing changed. Before: " + NumbersJson.summary(before.destinations) + ". After: " + NumbersJson.summary(after.destinations), actor);
            if (!Objects.equals(before.ipndLocation, after.ipndLocation)) {
                jobs.step(job, "emergency location differs after the save", "warning");
                history.record("number", d.uuid, "VOICE.NUMBER.IPND.CHANGED", "The emergency location was " + before.ipndLocation + " and is now " + after.ipndLocation
                        + " after a routing save; check it in the portal", actor);
            }
            return store.didByUuid(d.uuid);
        });
    }

    /** Routes a number for another lane (the ordering job fixes a new DID's alias-api routing). Shape is validated; ownership is the caller's business. */
    public void routeInternal(String number, List<Destination> list, Long actor) {
        DestinationRules.Context admin = new DestinationRules.Context();
        admin.admin = true;
        DestinationRules.validate(list, admin);
        DidRow d = store.didByNumber(number);
        long provider = d != null ? d.providerId : ops.defaultProvider(null);
        String resource = d != null ? d.uuid : "number:" + number;
        Write w = new Write("number", resource, "number.route", Collections.singletonList("did:" + number), "destinations: " + NumbersJson.summary(list), actor);
        ops.write(w, job -> {
            CarrierNumbers c = ops.numbers(provider);
            c.routeDid(number, list, null, null);
            CarrierDidDetail after = c.getDid(number);
            if (d != null) {
                cache(d, after);
            }
            history.record("number", resource, "VOICE.NUMBER.ROUTE", "Routing set to " + NumbersJson.summary(after.destinations), actor);
            return Boolean.TRUE;
        });
    }

    public Result<DidRow> setAlias(DidRow d, String alias, Long actor) {
        if (alias != null && alias.length() > 128) {
            throw NumbersOps.refuse("The alias is too long (128 characters at most)");
        }
        Write w = new Write("number", d.uuid, "number.update", Collections.singletonList("did:" + d.number), "alias: " + alias, actor);
        return ops.write(w, job -> {
            ops.numbers(d.providerId).setDid(d.number, alias, null);
            store.setDidAlias(d.id, alias);
            history.record("number", d.uuid, "VOICE.NUMBER.UPDATE", "Alias '" + StringUtils.defaultString(d.alias) + "' -> '" + StringUtils.defaultString(alias) + "'", actor);
            return store.didByUuid(d.uuid);
        });
    }

    /** Sets the emergency (IPND) location to an existing location of the number's domain (E[ipnd.edit]; an administrator may pick any). */
    public Result<DidRow> setEmergencyLocation(DidRow d, IpndRow loc, boolean admin, Long actor) {
        if (!admin && !NumbersOps.same(ops.domainOfIpnd(loc), ops.domainOfDid(d))) {
            throw NumbersOps.refuse("That emergency location does not belong to this number's domain");
        }
        Write w = new Write("number", d.uuid, "number.ipnd", Collections.singletonList("did:" + d.number), "emergency location " + loc.carrierId, actor);
        return ops.write(w, job -> {
            CarrierNumbers c = ops.numbers(d.providerId);
            c.setDid(d.number, null, loc.carrierId);
            jobs.step(job, "location posted", "ok");
            CarrierDidDetail after = c.getDid(d.number);
            if (!loc.carrierId.equals(after.ipndLocation)) {
                throw NumbersOps.refuse("The portal did not apply the emergency location (it shows " + after.ipndLocation + "); check the portal");
            }
            store.setDidIpnd(d.id, loc.carrierId);
            history.record("number", d.uuid, "VOICE.NUMBER.IPND", "Emergency location " + StringUtils.defaultString(d.ipndLocationId) + " -> " + loc.carrierId + " (" + loc.name + ")", actor);
            return store.didByUuid(d.uuid);
        });
    }

    /** Gives the number back to the carrier: irreversible, administrator only. */
    public Result<Boolean> cancel(DidRow d, Long actor) {
        Write w = new Write("number", d.uuid, "number.cancel", Collections.singletonList("did:" + d.number), "cancel " + d.number, actor);
        return ops.write(w, job -> {
            ops.numbers(d.providerId).cancelDid(d.number);
            store.removeDid(d.id);
            assignments.end(SubjectType.DID, null, d.number, Instant.now(), actor);
            history.record("number", d.uuid, "VOICE.NUMBER.CANCEL", "Number " + d.number + " cancelled", actor);
            return Boolean.TRUE;
        });
    }

    // ---------------------------------------------------------------- dialplans

    public Result<DialplanRow> createDialplan(long domainId, String name, String providerUuid, Long actor) {
        if (StringUtils.isBlank(name) || name.length() > 255) {
            throw NumbersOps.refuse("Enter a dialplan name (255 characters at most)");
        }
        long provider = ops.defaultProvider(providerUuid);
        String uuid = UUID.randomUUID().toString();
        Write w = new Write("dialplan", uuid, "dialplan.create", Collections.singletonList("dialplan:new"), "name: " + name + " domain " + domainId, actor);
        return ops.write(w, job -> {
            CarrierDialplan p = ops.numbers(provider).createDialplan(name);
            jobs.vendorRef(job, String.valueOf(p.carrierId));
            DialplanRow row = store.upsertDialplan(provider, String.valueOf(p.carrierId), p.name == null ? name : p.name, true, uuid);
            store.saveDialplanDestinations(row.id, "[]", true);
            assignments.assign(SubjectType.DIALPLAN, null, row.carrierId, domainId, false, Instant.now(), actor);
            history.record("dialplan", row.uuid, "VOICE.DIALPLAN.CREATE", "Dialplan '" + name + "' created for domain " + domainId, actor);
            return store.dialplanByUuid(row.uuid);
        });
    }

    /** Destinations are written only when the dialplan holds nothing but target types the editor understands (RINGALL, ANSWER, PLAYBACK would be lost). */
    public Result<DialplanRow> updateDialplan(DialplanRow d, String name, Boolean active, List<Destination> destinations, DestinationRules.Context ctx, Long actor) {
        if (destinations != null) {
            DestinationRules.validate(destinations, ctx);
        }
        if (name != null && (name.isEmpty() || name.length() > 255)) {
            throw NumbersOps.refuse("Enter a dialplan name (255 characters at most)");
        }
        Write w = new Write("dialplan", d.uuid, "dialplan.update", Collections.singletonList("dialplan:" + d.carrierId),
                "name: " + name + " active: " + active + (destinations == null ? "" : " destinations: " + NumbersJson.summary(destinations)), actor);
        return ops.write(w, job -> {
            CarrierNumbers c = ops.numbers(d.providerId);
            if (destinations != null) {
                CarrierDialplan cur = c.getDialplan(Long.parseLong(d.carrierId));
                if (!editable(cur)) {
                    throw NumbersOps.refuse("This dialplan uses destination types that cannot be edited here (for example RINGALL); change them in the OTW portal. Name and active state can still be changed.");
                }
            }
            CarrierDialplan after = c.editDialplan(Long.parseLong(d.carrierId), name, active, destinations);
            jobs.step(job, "dialplan saved", "ok");
            store.upsertDialplan(d.providerId, d.carrierId, after.name == null ? d.name : after.name, !"inactive".equalsIgnoreCase(after.status));
            store.saveDialplanDestinations(d.id, NumbersJson.toJson(after.destinations), editable(after));
            history.record("dialplan", d.uuid, "VOICE.DIALPLAN.UPDATE", "Dialplan saved" + (name == null ? "" : ": name '" + name + "'")
                    + (destinations == null ? "" : ". Destinations: " + NumbersJson.summary(after.destinations)), actor);
            return store.dialplanByUuid(d.uuid);
        });
    }

    public Result<Boolean> deleteDialplan(DialplanRow d, Long actor) {
        List<DidRow> using = store.didsWithFirstDestination("DIALPLAN/" + d.carrierId);
        if (!using.isEmpty()) {
            throw NumbersOps.refuse("Numbers still route to this dialplan (" + using.get(0).number + (using.size() > 1 ? " and " + (using.size() - 1) + " more" : "") + "); route them elsewhere first");
        }
        Write w = new Write("dialplan", d.uuid, "dialplan.delete", Collections.singletonList("dialplan:" + d.carrierId), "delete dialplan " + d.carrierId, actor);
        return ops.write(w, job -> {
            ops.numbers(d.providerId).deleteDialplan(Long.parseLong(d.carrierId));
            store.removeDialplan(d.id);
            assignments.end(SubjectType.DIALPLAN, null, d.carrierId, Instant.now(), actor);
            history.record("dialplan", d.uuid, "VOICE.DIALPLAN.DELETE", "Dialplan '" + d.name + "' deleted", actor);
            return Boolean.TRUE;
        });
    }

    /** True unless the dialplan holds targets the destination editor cannot write back. */
    static boolean editable(CarrierDialplan p) {
        return !(p instanceof OtwNumbers.Dialplan) || !OtwNumbers.hasUnsupportedTargets(((OtwNumbers.Dialplan) p).rawTargets);
    }

    /** A number as the caller typed it: digits and a range {@code #} only. */
    static String normalise(String n) {
        return n == null ? "" : n.trim().replaceAll("[\\s+-]", "");
    }

    /**
     * Points numbers at a dialplan. The portal replaces every other destination of each number, so the previous routing is recorded in the number's
     * History first. The numbers and the dialplan must belong to one domain (an administrator may assign across when one side is unassigned).
     */
    public Result<List<String>> assignNumbers(DialplanRow d, List<String> numbers, boolean admin, Long actor) {
        List<DidRow> rows = new ArrayList<>();
        Long domain = ops.domainOfDialplan(d);
        for (String raw : numbers) {
            String n = normalise(raw);
            DidRow row = store.didByNumber(n);
            if (row == null) {
                throw NumbersOps.refuse("Number " + n + " was not found");
            }
            Long nd = ops.domainOfDid(row);
            boolean ok = NumbersOps.same(nd, domain) || (admin && (nd == null || domain == null));
            if (!ok) {
                throw NumbersOps.refuse("Number " + n + " does not belong to the dialplan's domain");
            }
            rows.add(row);
        }
        if (rows.isEmpty()) {
            throw NumbersOps.refuse("Choose at least one number");
        }
        List<String> keys = new ArrayList<>();
        keys.add("dialplan:" + d.carrierId);
        List<String> ns = new ArrayList<>();
        for (DidRow r : rows) {
            keys.add("did:" + r.number);
            ns.add(r.number);
        }
        Write w = new Write("dialplan", d.uuid, "dialplan.assign", keys, "numbers: " + String.join(",", ns) + " (replaces their other destinations)", actor);
        return ops.write(w, job -> {
            for (DidRow r : rows) {
                history.record("number", r.uuid, "VOICE.DIALPLAN.ASSIGN", "Routed to dialplan '" + d.name + "'. Replaced routing: "
                        + (r.destinationsJson == null ? StringUtils.defaultString(r.firstDestination, "(unknown)") : NumbersJson.summary(NumbersJson.parse(r.destinationsJson))), actor);
            }
            ops.numbers(d.providerId).assignDialplan(Long.parseLong(d.carrierId), ns);
            jobs.step(job, "numbers assigned", "ok");
            Destination dest = new Destination(Destination.Type.DIALPLAN, d.carrierId);
            for (DidRow r : rows) {
                store.saveDestinations(r.id, NumbersJson.toJson(Collections.singletonList(dest)), "DIALPLAN/" + d.carrierId);
                store.setDidTrunk(r.id, null);
            }
            history.record("dialplan", d.uuid, "VOICE.DIALPLAN.ASSIGN", "Numbers assigned: " + String.join(", ", ns), actor);
            return ns;
        });
    }

    /** For another lane: the same carrier write, no domain check (the caller is an administrative job). */
    public void assignInternal(long dialplanCarrierId, List<String> numbers, Long actor) {
        DialplanRow d = store.dialplanByCarrierId(String.valueOf(dialplanCarrierId));
        if (d == null) {
            throw NumbersOps.refuse("Dialplan " + dialplanCarrierId + " was not found; run the dialplans sync");
        }
        assignNumbers(d, numbers, true, actor);
    }

    // ---------------------------------------------------------------- lookups for other lanes

    public OwnerRef findOwner(String number, Instant instant) {
        return assignments.owner(SubjectType.DID, null, normalise(number), instant);
    }

    /** The trunk that rates a number's inbound calls and DID price at {@code instant}, or null (DESIGN 6.4). */
    public TrunkRef ratingTrunk(String number, Instant instant) {
        DidRow d = store.didCovering(normalise(number));
        if (d == null) {
            return null;
        }
        Long id = store.didTrunkAt(d.id, instant);
        TrunkRow t = id == null ? null : store.trunkByIdAny(id);
        return t == null ? null : NumbersOps.ref(t, assignments.resolve(SubjectType.TRUNK, t.key(), instant));
    }
}
