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
package org.apache.cloudstack.voice.ordering;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntSupplier;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.carrier.CarrierDid;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.CarrierOrderResult;
import org.apache.cloudstack.voice.carrier.CarrierOrdering;
import org.apache.cloudstack.voice.carrier.CarrierQuote;
import org.apache.cloudstack.voice.carrier.otw.OtwException;
import org.apache.cloudstack.voice.carrier.otw.OtwOrdering;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.LimitType;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.cloudstack.voice.spi.VoiceNumberService;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Quote, order, finish and cancel (DESIGN 5.2). The rules that protect the money:
 * <ul>
 * <li>a quote is a row and can be used once: {@link OrderRow.Repo#claim} moves it from quoted to submitted before anything is sent;</li>
 * <li>the caller must confirm the price it saw; the carrier is re-quoted just before the confirm and a different price stops the order;</li>
 * <li>the numbers lane must be installed (new numbers must be routed), and the DID limit, the write guard and the domain are checked first;</li>
 * <li>the confirm POST is sent once. A refusal is a failure; an unknown outcome is {@code timedout}, never a retry (finish-order looks for the numbers).</li>
 * </ul>
 */
public class OrderFlow {
    static final long QUOTE_MINUTES = 15;
    static final long POLL_MILLIS = 15_000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** What a provider's driver gives the flow. {@code numbers} is null when the numbers facet is not installed. */
    public static class Carrier {
        public final long providerId;
        public final CarrierOrdering ordering;
        public final CarrierNumbers numbers;

        public Carrier(long providerId, CarrierOrdering ordering, CarrierNumbers numbers) {
            this.providerId = providerId;
            this.ordering = ordering;
            this.numbers = numbers;
        }
    }

    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final OrderRow.Repo repo;
    private final WriteGuard guard;
    private final JobService jobs;
    private final HistoryService history;
    private final AssignmentService assignments;
    private final LimitService limits;
    private final VoiceNumberService numberService;
    private final IntSupplier timeoutSeconds;
    private final Clock clock;
    private final Sleeper sleeper;

    public OrderFlow(OrderRow.Repo repo, WriteGuard guard, JobService jobs, HistoryService history, AssignmentService assignments, LimitService limits,
            VoiceNumberService numberService, IntSupplier timeoutSeconds, Clock clock, Sleeper sleeper) {
        this.repo = repo;
        this.guard = guard;
        this.jobs = jobs;
        this.history = history;
        this.assignments = assignments;
        this.limits = limits;
        this.numberService = numberService;
        this.timeoutSeconds = timeoutSeconds;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    // ---------------------------------------------------------------- quote

    public OrderRow quote(Carrier c, String kind, long domainId, String suburb, String locationId, String locationName, int size, Long userId) {
        if ("mobile".equals(kind)) {
            throw refuse("Mobile numbers are not offered: Austin cannot provide them");
        }
        boolean geographic = "geographic".equals(kind);
        if (!geographic && !"1300".equals(kind) && !"1800".equals(kind)) {
            throw refuse("Unknown kind " + kind + ": use geographic, 1300 or 1800");
        }
        int n = geographic ? size : 1;
        if (geographic && n != 1 && n != 10 && n != 100) {
            throw refuse("A geographic order is for 1, 10 or 100 numbers");
        }
        if (geographic && (StringUtils.isBlank(suburb) || StringUtils.isBlank(locationId))) {
            throw refuse("A geographic quote needs a suburb and an emergency location");
        }
        limits.check(domainId, LimitType.DIDS, n + repo.pendingNumbers(domainId));
        if (geographic) {
            Long owner = assignments.resolve(SubjectType.IPND_LOCATION, locationId, clock.instant());
            if (owner != null && owner != domainId) {
                throw refuse("That emergency location belongs to another customer");
            }
        }
        CarrierQuote q = carrierQuote(c, kind, suburb, locationId, n);
        OrderRow o = new OrderRow();
        o.uuid = UUID.randomUUID().toString();
        o.providerId = c.providerId;
        o.kind = kind;
        o.domainId = domainId;
        o.suburb = geographic ? suburb : null;
        o.ipndLocationId = geographic ? locationId : null;
        o.ipndLocationName = geographic ? locationName : null;
        o.rangeSize = n;
        o.priceMonth = q.pricePerMonth;
        o.setupFee = q.setupFee;
        o.quoteExpires = clock.instant().plusSeconds(QUOTE_MINUTES * 60);
        o.userId = userId;
        repo.insert(o);
        history.record("order", o.uuid, "VOICE.ORDER.QUOTE", "Quote for " + n + " " + kind + " number(s): $" + o.priceMonth + "/month"
                + (o.setupFee == null ? "" : ", setup $" + o.setupFee) + " (GST inclusive)", userId);
        return o;
    }

    private static CarrierQuote carrierQuote(Carrier c, String kind, String suburb, String locationId, int n) {
        return "geographic".equals(kind) ? c.ordering.quoteGeographic(suburb, locationId, n) : c.ordering.quoteSpecial(kind);
    }

    // ---------------------------------------------------------------- order

    /** Steps 1 to 7 of the order job. Returns the order; throws a user-visible refusal when nothing (or only part) was done. */
    public OrderRow order(Carrier c, String orderUuid, String confirmedPrice, List<Destination> routing, Long userId) {
        OrderRow o = repo.find(orderUuid);
        if (o == null) {
            throw refuse("Order not found");
        }
        if (!OrderRow.QUOTED.equals(o.state)) {
            throw refuse("This quote was already used (" + o.state + "). Get a new quote to order again.");
        }
        if (clock.instant().isAfter(o.quoteExpires)) {
            throw refuse("The quote expired after " + QUOTE_MINUTES + " minutes. Get a new quote.");
        }
        if (!samePrice(o.priceMonth, confirmedPrice)) {
            throw refuse("The confirmed price $" + confirmedPrice + " is not the quoted price $" + o.priceMonth + ". Nothing was ordered.");
        }
        if (c.numbers == null || numberService == null) {
            throw refuse("Ordering needs the numbers area to route new numbers; it is not installed. Nothing was ordered.");
        }
        validateRouting(routing);
        // the write guard throws when the area is off or the order is not on the lab allowlist, and says dryrun by returning RECORD_ONLY
        WriteGuard.Verdict verdict = guard.check(Area.ORDERING, Collections.singletonList("order:" + o.kind));
        Mode mode = guard.mode(Area.ORDERING);
        String job = jobs.start("order", o.uuid, "order", mode, requestText(o, routing), userId);
        if (verdict == WriteGuard.Verdict.RECORD_ONLY) {
            jobs.step(job, "dryrun", "would confirm " + o.rangeSize + " " + o.kind + " number(s) at $" + o.priceMonth + "/month; nothing sent");
            jobs.finish(job, JobState.COMPLETED, "dry run: the order was not sent (voice.ordering.mode=dryrun)", null);
            history.record("order", o.uuid, "VOICE.ORDER.SUBMIT", "Dry run: the order was not sent", userId);
            return o;
        }
        long pending = repo.pendingNumbers(o.domainId);
        return limits.checkedCreate(o.domainId, LimitType.DIDS, o.rangeSize + pending, () -> submit(c, o, job, routing, userId));
    }

    private OrderRow submit(Carrier c, OrderRow o, String job, List<Destination> routing, Long userId) {
        Set<String> before;
        try {
            before = didKeys(c.numbers);
        } catch (RuntimeException e) {
            // nothing has been sent: the quote stays usable
            jobs.finish(job, JobState.FAILED, null, "Could not read the number list before ordering; nothing was ordered: " + e.getMessage());
            throw refuse("Could not read the number list before ordering; nothing was ordered: " + e.getMessage());
        }
        jobs.step(job, "before-snapshot", before.size() + " numbers on the account");
        if (!repo.claim(o.uuid, job, routingText(routing), String.join(",", before))) {
            jobs.finish(job, JobState.FAILED, null, "The quote was already used");
            throw refuse("This quote was already used. Nothing was ordered.");
        }
        o.state = OrderRow.SUBMITTED;
        o.jobUuid = job;
        o.routingJson = routingText(routing);
        o.beforeNumbers = String.join(",", before);
        CarrierQuote fresh;
        try {
            fresh = carrierQuote(c, o.kind, o.suburb, o.ipndLocationId, o.rangeSize);
        } catch (RuntimeException e) {
            return fail(o, job, userId, "Could not re-check the price; nothing was ordered: " + e.getMessage());
        }
        if (!samePrice(o.priceMonth, fresh.pricePerMonth)) {
            return fail(o, job, userId, "The price changed from $" + o.priceMonth + " to $" + fresh.pricePerMonth + " since the quote; nothing was ordered");
        }
        jobs.step(job, "requote", "price unchanged at $" + o.priceMonth);
        CarrierOrderResult result;
        try {
            jobs.step(job, "confirm", "sending the confirm once");
            history.record("order", o.uuid, "VOICE.ORDER.SUBMIT", "Order sent to the carrier: " + o.rangeSize + " " + o.kind + " number(s) at $" + o.priceMonth + "/month", userId);
            result = c.ordering.confirm(fresh);
        } catch (OtwOrdering.OutcomeUnknown e) {
            o.state = OrderRow.TIMEDOUT;
            o.error = e.getMessage();
            repo.save(o);
            jobs.step(job, "confirm", "outcome unknown: " + e.getMessage());
            jobs.finish(job, JobState.TIMED_OUT, "The order may have been sent; use Finish order once the numbers appear", e.getMessage());
            history.record("order", o.uuid, "VOICE.ORDER.SUBMIT", "Outcome unknown: " + e.getMessage(), userId);
            return o;
        } catch (RuntimeException e) {
            return fail(o, job, userId, e.getMessage());
        }
        o.state = OrderRow.SENT;
        o.numbers = result.numbers;
        repo.save(o);
        jobs.step(job, "confirm", "sent" + (result.numbers == null ? "; the portal did not name the numbers" : "; numbers " + result.numbers));
        return complete(c, o, job, routing, timeoutSeconds.getAsInt(), userId);
    }

    private OrderRow fail(OrderRow o, String job, Long userId, String message) {
        o.state = OrderRow.FAILED;
        o.error = message;
        repo.save(o);
        jobs.finish(job, JobState.FAILED, null, message);
        history.record("order", o.uuid, "VOICE.ORDER.SUBMIT", "Order failed: " + message, userId);
        throw refuse(message);
    }

    /** Re-runs steps 4 to 7 for an order that was sent: the numbers are found, assigned and routed. No confirm is ever sent here. */
    public OrderRow finishOrder(Carrier c, String orderUuid, List<Destination> routing, Long userId) {
        OrderRow o = repo.find(orderUuid);
        if (o == null) {
            throw refuse("Order not found");
        }
        if (!OrderRow.SENT.equals(o.state) && !OrderRow.TIMEDOUT.equals(o.state)) {
            throw refuse("Only an order that was sent can be finished (this one is " + o.state + ")");
        }
        if (c.numbers == null || numberService == null) {
            throw refuse("Finishing an order needs the numbers area; it is not installed");
        }
        validateRouting(routing);
        List<Destination> use = routing == null || routing.isEmpty() ? parseRouting(o.routingJson) : routing;
        if (routing != null && !routing.isEmpty()) {
            o.routingJson = routingText(routing);
        }
        String job = jobs.start("order", o.uuid, "order-finish", guard.mode(Area.ORDERING), requestText(o, use), userId);
        o.jobUuid = job;
        return complete(c, o, job, use, 0, userId);
    }

    /** Steps 4 to 7: find the new numbers, assign them to the domain, route them, check the emergency location. */
    OrderRow complete(Carrier c, OrderRow o, String job, List<Destination> routing, int waitSeconds, Long userId) {
        List<String> keys = NumberKeys.keys(o.numbers);
        if (keys.isEmpty()) {
            keys = discover(c, o, job, waitSeconds);
            if (keys.isEmpty()) {
                o.state = OrderRow.TIMEDOUT;
                o.error = "order sent; numbers not yet visible";
                repo.save(o);
                jobs.finish(job, JobState.TIMED_OUT, "Order sent; numbers not yet visible. Use Finish order once the number sync finds them.", null);
                return o;
            }
            o.numbers = String.join(",", keys);
        }
        o.state = OrderRow.SENT;
        o.error = null;
        repo.save(o);
        Instant now = clock.instant();
        try {
            for (String key : keys) {
                Long owner = assignments.resolve(SubjectType.DID, key, now);
                if (owner == null) {
                    assignments.assign(SubjectType.DID, o.providerId, key, o.domainId, false, now, userId);
                } else if (owner != o.domainId) {
                    throw new IllegalStateException(key + " is already assigned to another customer");
                }
                history.record("number", key, "VOICE.ORDER.NUMBER", "Ordered (order " + o.uuid + ")", userId);
            }
            if (o.ipndLocationId != null && assignments.resolve(SubjectType.IPND_LOCATION, o.ipndLocationId, now) == null) {
                assignments.assign(SubjectType.IPND_LOCATION, o.providerId, o.ipndLocationId, o.domainId, false, now, userId);
            }
            jobs.step(job, "assign", keys.size() + " number key(s) assigned to the domain");
        } catch (RuntimeException e) {
            o.error = "Numbers ordered but not assigned: " + e.getMessage();
            repo.save(o);
            jobs.finish(job, JobState.FAILED, null, o.error);
            throw refuse(o.error);
        }
        if (routing == null || routing.isEmpty()) {
            jobs.step(job, "route", "no routing given: the numbers are on OTW's default route (alias api) until they are routed");
            jobs.finish(job, JobState.COMPLETED, "Ordered " + o.numbers + ". Not routed yet: use Finish order with a destination.", null);
            history.record("order", o.uuid, "VOICE.ORDER.FINISH", "Ordered " + o.numbers + "; routing still to do", userId);
            return o;
        }
        try {
            for (String key : keys) {
                numberService.route(key, routing, userId);
            }
            jobs.step(job, "route", "routed " + keys.size() + " number key(s)");
        } catch (RuntimeException e) {
            o.error = "Numbers ordered and assigned, routing failed: " + e.getMessage();
            repo.save(o);
            jobs.finish(job, JobState.FAILED, null, o.error);
            history.record("order", o.uuid, "VOICE.ORDER.FINISH", o.error, userId);
            throw refuse(o.error);
        }
        o.state = OrderRow.COMPLETED;
        repo.save(o);
        checkIpnd(c, o, keys, job);
        jobs.finish(job, JobState.COMPLETED, "Ordered and routed " + o.numbers, null);
        history.record("order", o.uuid, "VOICE.ORDER.FINISH", "Ordered and routed " + o.numbers, userId);
        return o;
    }

    /** Step 7 verifies only: the order form carried the emergency location, so it should be on the new DID already. */
    private void checkIpnd(Carrier c, OrderRow o, List<String> keys, String job) {
        if (o.ipndLocationId == null) {
            return;
        }
        try {
            for (CarrierDid d : c.numbers.listDids()) {
                String k = NumberKeys.key(d.number);
                if (k != null && keys.contains(k)) {
                    if (d.ipndLocationId != null && !o.ipndLocationId.equals(d.ipndLocationId)) {
                        jobs.step(job, "ipnd", "WARNING: " + k + " has emergency location " + d.ipndLocationId + ", expected " + o.ipndLocationId);
                        history.record("number", k, "VOICE.ORDER.IPND", "Emergency location is " + d.ipndLocationId + ", the order asked for " + o.ipndLocationId, null);
                    } else {
                        jobs.step(job, "ipnd", k + " emergency location ok");
                    }
                }
            }
        } catch (RuntimeException e) {
            jobs.step(job, "ipnd", "not checked: " + e.getMessage());
        }
    }

    /** The order's numbers are the ones on the account now that were not there before the confirm, with OTW's default alias {@code api}. */
    private List<String> discover(Carrier c, OrderRow o, String job, int waitSeconds) {
        Set<String> before = new LinkedHashSet<>(Arrays.asList(StringUtils.split(StringUtils.defaultString(o.beforeNumbers), ',')));
        long deadline = clock.millis() + waitSeconds * 1000L;
        while (true) {
            List<String> found = new ArrayList<>();
            try {
                for (CarrierDid d : c.numbers.listDids()) {
                    String k = NumberKeys.key(d.number);
                    if (k != null && !before.contains(k) && "api".equalsIgnoreCase(d.alias)) {
                        found.add(k);
                    }
                }
            } catch (RuntimeException e) {
                jobs.step(job, "find-numbers", "list failed: " + e.getMessage());
            }
            int size = NumberKeys.size(found);
            if (size == o.rangeSize) {
                jobs.step(job, "find-numbers", "found " + String.join(",", found));
                return found;
            }
            if (size > o.rangeSize) {
                jobs.step(job, "find-numbers", "ambiguous: " + size + " new numbers with alias api for an order of " + o.rangeSize + "; not guessing");
                return new ArrayList<>();
            }
            if (clock.millis() >= deadline) {
                jobs.step(job, "find-numbers", size == 0 ? "no new number yet" : "only " + size + " of " + o.rangeSize + " new numbers visible");
                return new ArrayList<>();
            }
            try {
                sleeper.sleep(POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new ArrayList<>();
            }
        }
    }

    private static Set<String> didKeys(CarrierNumbers numbers) {
        Set<String> out = new LinkedHashSet<>();
        for (CarrierDid d : numbers.listDids()) {
            String k = NumberKeys.key(d.number);
            out.add(k == null ? d.number : k);
        }
        return out;
    }

    // ---------------------------------------------------------------- cancel

    /** Gives a number back (irreversible). The caller types the number to confirm; the write guard (numbers area, key {@code did:<number>}) runs first. */
    public String cancelNumber(Carrier c, String number, String confirmation, Long userId) {
        String key = NumberKeys.key(number);
        if (key == null) {
            throw refuse("Not a number: " + number);
        }
        if (!key.equals(NumberKeys.key(confirmation))) {
            throw refuse("Type the number " + key + " to confirm. Cancelling a number cannot be undone.");
        }
        if (c.numbers == null) {
            throw refuse("Cancelling a number needs the numbers area; it is not installed");
        }
        WriteGuard.Verdict verdict = guard.check(Area.NUMBERS, Collections.singletonList("did:" + key));
        Mode mode = guard.mode(Area.NUMBERS);
        Instant now = clock.instant();
        Long owner = assignments.resolve(SubjectType.DID, key, now);
        String job = jobs.start("number", key, "cancel", mode, "cancel " + key + (owner == null ? " (unassigned)" : " (domain " + owner + ")"), userId);
        if (verdict == WriteGuard.Verdict.RECORD_ONLY) {
            jobs.step(job, "dryrun", "would cancel " + key + "; nothing sent");
            jobs.finish(job, JobState.COMPLETED, "dry run: the number was not cancelled (voice.numbers.mode=dryrun)", null);
            history.record("number", key, "VOICE.NUMBER.CANCEL", "Dry run: cancel not sent", userId);
            return "dry run: " + key + " was not cancelled";
        }
        try {
            c.numbers.cancelDid(key);
            jobs.step(job, "cancel", "sent");
        } catch (OtwException.SessionExpired e) {
            jobs.finish(job, JobState.FAILED, null, e.getMessage());
            throw refuse("The session expired before the cancel was sent; nothing was cancelled. Try again.");
        } catch (RuntimeException e) {
            jobs.finish(job, JobState.FAILED, null, e.getMessage());
            throw refuse("Cancel failed: " + e.getMessage());
        }
        try {
            if (assignments.end(SubjectType.DID, c.providerId, key, now, userId)) {
                jobs.step(job, "assignment", "ended");
            }
        } catch (RuntimeException e) {
            jobs.step(job, "assignment", "number cancelled but its assignment was not ended: " + e.getMessage());
        }
        jobs.finish(job, JobState.COMPLETED, "Cancelled " + key, null);
        history.record("number", key, "VOICE.NUMBER.CANCEL", "Cancelled" + (owner == null ? "" : " (was assigned to domain " + owner + ")"), userId);
        return "cancelled " + key;
    }

    // ---------------------------------------------------------------- helpers

    static boolean samePrice(String a, String b) {
        try {
            return a != null && b != null && new BigDecimal(a.trim()).compareTo(new BigDecimal(b.trim())) == 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static List<Destination> parseRouting(String json) {
        if (StringUtils.isBlank(json)) {
            return new ArrayList<>();
        }
        try {
            List<Destination> l = MAPPER.readValue(json, new TypeReference<List<Destination>>() { });
            return l == null ? new ArrayList<>() : l;
        } catch (IOException e) {
            throw refuse("The routing is not valid JSON: " + e.getMessage());
        }
    }

    static void validateRouting(List<Destination> routing) {
        if (routing == null) {
            return;
        }
        for (Destination d : routing) {
            if (d == null || d.type == null) {
                throw refuse("Every routing destination needs a type");
            }
            if (d.type != Destination.Type.VOICEMAIL && d.type != Destination.Type.HANGUP && StringUtils.isBlank(d.target)) {
                throw refuse("The " + d.type + " destination needs a target");
            }
        }
    }

    private static String routingText(List<Destination> routing) {
        if (routing == null || routing.isEmpty()) {
            return null;
        }
        try {
            return MAPPER.writeValueAsString(routing);
        } catch (IOException e) {
            throw refuse("The routing could not be stored");
        }
    }

    private static String requestText(OrderRow o, List<Destination> routing) {
        return "order " + o.rangeSize + " " + o.kind + " number(s) for domain " + o.domainId + " at $" + o.priceMonth + "/month"
                + (routing == null || routing.isEmpty() ? "; no routing given" : "; route to " + routing.size() + " destination(s)");
    }
}
