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

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.inject.Inject;

import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.siteconnection.spi.AddressCandidate;
import org.apache.cloudstack.siteconnection.spi.AddressLookup;
import org.apache.cloudstack.siteconnection.spi.AddressLookupBusyException;
import org.apache.cloudstack.siteconnection.spi.AddressLookupRegistry;
import org.apache.cloudstack.voice.carrier.CarrierIpndCreate;
import org.apache.cloudstack.voice.carrier.CarrierIpndCreated;
import org.apache.cloudstack.voice.carrier.CarrierIpndDetail;
import org.apache.cloudstack.voice.carrier.CarrierNumbers;
import org.apache.cloudstack.voice.carrier.otw.OtwNumbers;
import org.apache.cloudstack.voice.numbers.NumbersOps.Result;
import org.apache.cloudstack.voice.numbers.NumbersOps.Write;
import org.apache.cloudstack.voice.numbers.NumbersStore.DidRow;
import org.apache.cloudstack.voice.numbers.NumbersStore.IpndRow;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.CallPriority;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.SubjectType;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Emergency (IPND) locations (DESIGN 21): the LocID search through Site Connections' Carbon client (core-context registry, shared budget,
 * manual entry as the fallback), and the OTW writes, each through {@link NumbersOps#write} (WriteGuard area {@code numbers}, allowlist keys
 * {@code ipnd:new}, {@code ipnd:<carrier id>} and {@code did:<number>}). OTW has no edit, so a changed address is a replace: create, move every
 * number, check each, then delete the old location. A write is never retried.
 */
public class NumbersIpnd {
    private static final Logger LOG = LogManager.getLogger(NumbersIpnd.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    static final long CACHE_MS = 24L * 3600 * 1000;
    static final int CACHE_MAX = 500;
    /** OTW's {@code update_date} is portal time; the portal runs on AEST like its CDRs. */
    private static final ZoneId PORTAL_ZONE = ZoneId.of("Australia/Brisbane");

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
    @Autowired(required = false)
    private AddressLookupRegistry lookups;

    private final Map<String, Object[]> cache = new ConcurrentHashMap<>();
    private volatile ExecutorService matcher;
    private volatile String matchJob;

    /** What the create and replace commands carry. Contact phone is customer data: it is posted to OTW, never logged or put in a job request. */
    public static final class Spec {
        public long domainId;
        public String providerUuid;
        public String name;
        public String locId;
        public String locSource;
        /** Carbon's structured address of the picked candidate, as text values. */
        public Map<String, String> parts = new LinkedHashMap<>();
        public String formatted;
        /** Free text typed by a person (manual LocID path); used when no parts were picked. */
        public String rawAddress;
        public String contactName1;
        public String contactName2;
        public String contactPhone;
        public String findingName;
        public String otwAddress;
        public List<String> numbers = new ArrayList<>();
        public boolean allowDuplicate;
        /** Run OTW's step 1 only and report its validated candidates; nothing is created. */
        public boolean validateOnly;
        public Long actor;
    }

    // ---------------------------------------------------------------- the LocID source

    /** The lookup to use: {@code voice.ipnd.locid.provider} when set, else the only registered one; null means manual entry only. */
    AddressLookup lookup() {
        List<AddressLookup> all = lookups == null ? Collections.<AddressLookup>emptyList() : lookups.lookups();
        String want = NumbersConfig.IpndLocIdProvider.value();
        if (StringUtils.isNotBlank(want)) {
            for (AddressLookup l : all) {
                if (want.trim().equals(l.providerUuid())) {
                    return l.providerReady() ? l : null;
                }
            }
            return null;
        }
        List<AddressLookup> ready = new ArrayList<>();
        for (AddressLookup l : all) {
            if (l.providerReady()) {
                ready.add(l);
            }
        }
        return ready.size() == 1 ? ready.get(0) : null;
    }

    /** The answer of a search: candidates in the order to show, the source state and, when busy, the wait. */
    public static final class Search {
        public final List<AddressCandidate> candidates = new ArrayList<>();
        /** {@code carbon}, {@code manual} (no lookup available) or {@code busy}. */
        public String state;
        public int retryAfter;
        public String message;
    }

    static String cacheKey(String q) {
        return q == null ? "" : q.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", " ").trim();
    }

    /**
     * Order shown to the user (DESIGN 21.3a): the domain's own Site Connections LocIDs (no carrier call), then Carbon's candidates for the query
     * (one call, cached 24 hours), then manual entry (the caller always offers it). Over the lookup budget the answer is {@code busy}, never queued.
     */
    public Search search(Long domainId, String query) {
        Search s = new Search();
        AddressLookup l = lookup();
        if (l == null) {
            s.state = "manual";
            s.message = "No Carbon address search is available (Site Connections has no single enabled Carbon provider, or voice.ipnd.locid.provider names another); enter the LocID by hand.";
            return s;
        }
        if (domainId != null) {
            try {
                s.candidates.addAll(l.knownLocations(domainId));
            } catch (RuntimeException e) {
                LOG.debug("Known locations of domain {} unavailable: {}", domainId, e.getMessage());
            }
        }
        s.state = "carbon";
        if (StringUtils.isBlank(query)) {
            return s;
        }
        String key = cacheKey(query);
        Object[] hit = cache.get(key);
        long now = System.currentTimeMillis();
        if (hit != null && now - (Long) hit[0] < CACHE_MS) {
            @SuppressWarnings("unchecked")
            List<AddressCandidate> c = (List<AddressCandidate>) hit[1];
            s.candidates.addAll(c);
            return s;
        }
        try {
            List<AddressCandidate> found = l.search(query.trim());
            if (cache.size() >= CACHE_MAX) {
                cache.clear();
            }
            cache.put(key, new Object[] {now, found});
            s.candidates.addAll(found);
        } catch (AddressLookupBusyException e) {
            s.state = "busy";
            s.retryAfter = e.getRetryAfterSeconds();
            s.message = e.getMessage();
        } catch (RuntimeException e) {
            s.state = "manual";
            s.message = "The Carbon address search failed (" + e.getMessage() + "); enter the LocID by hand.";
        }
        return s;
    }

    // ---------------------------------------------------------------- detail refresh (sync and on demand)

    static Instant portalTime(String s) {
        if (StringUtils.isBlank(s) || s.startsWith("0000")) {
            return null;
        }
        try {
            return LocalDateTime.parse(s.trim(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atZone(PORTAL_ZONE).toInstant();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Reads OTW's structured record and upload errors (two reads) and stores them. */
    public IpndRow refreshDetail(IpndRow l, CallPriority prio) {
        CarrierNumbers c = ops.numbers(l.providerId);
        if (c instanceof OtwNumbers) {
            c = ((OtwNumbers) c).at(prio);
        }
        CarrierIpndDetail d = c.ipndDetail(l.carrierId);
        List<String> errors = c.ipndUploadErrors(l.carrierId);
        String json;
        try {
            json = MAPPER.writeValueAsString(d.service);
        } catch (JsonProcessingException e) {
            json = null;
        }
        store.saveIpndDetail(l.id, json, d.contactName, d.contactNumber, d.listCode, portalTime(d.updated), errors.isEmpty() ? null : String.join("; ", errors));
        return store.ipndByUuid(l.uuid);
    }

    static Map<String, String> service(IpndRow l) {
        Map<String, String> out = new LinkedHashMap<>();
        if (StringUtils.isBlank(l.addressJson)) {
            return out;
        }
        try {
            JsonNode j = MAPPER.readTree(l.addressJson);
            Iterator<Map.Entry<String, JsonNode>> it = j.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                out.put(e.getKey(), e.getValue().asText());
            }
        } catch (java.io.IOException e) {
            LOG.debug("Bad address_json on location {}", l.carrierId);
        }
        return out;
    }

    // ---------------------------------------------------------------- create

    /** The OTW request for a spec: Carbon's parts (components or free text) or the typed free text, plus contact and name. */
    static CarrierIpndCreate request(Spec s) {
        CarrierIpndCreate c;
        if (s.parts != null && !s.parts.isEmpty()) {
            c = IpndAddress.fromParts(s.parts, s.formatted);
        } else {
            c = new CarrierIpndCreate();
            c.rawAddress = StringUtils.defaultIfBlank(s.rawAddress, s.formatted);
            c.expectedAddress = c.rawAddress;
        }
        c.contactName1 = s.contactName1;
        c.contactName2 = s.contactName2;
        c.contactPhone = s.contactPhone;
        c.findingName = s.findingName;
        c.locationName = s.name;
        c.addressChoice = StringUtils.trimToNull(s.otwAddress);
        c.validateOnly = s.validateOnly;
        return c;
    }

    /** The exact step-1 fields a live run would post (dry-run preview); the contact phone is shown masked. */
    static String preview(CarrierIpndCreate c) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : OtwNumbers.step1Changes(c).entrySet()) {
            if (e.getValue() == null || String.valueOf(e.getValue()).isEmpty()) {
                continue;
            }
            String v = String.valueOf(e.getValue());
            if ("contact_phone".equals(e.getKey())) {
                v = v.length() > 4 ? StringUtils.repeat('*', v.length() - 3) + v.substring(v.length() - 3) : "***";
            }
            sb.append(sb.length() == 0 ? "" : ", ").append(e.getKey()).append('=').append(v);
        }
        return sb + "; then the step-2 address confirmation and the name '" + c.locationName + "'";
    }

    static void validate(Spec s) {
        if (StringUtils.isBlank(s.name) || s.name.length() > 100) {
            throw NumbersOps.refuse("Name the location (100 characters at most), e.g. \"Customer, LOCALITY, STATE\"");
        }
        if (StringUtils.isBlank(s.contactName1) || s.contactName1.length() > 40 || StringUtils.length(s.contactName2) > 40 || StringUtils.length(s.findingName) > 40) {
            throw NumbersOps.refuse("The contact name (surname or organisation) is required; each name field is 40 characters at most");
        }
        String phone = StringUtils.defaultString(s.contactPhone).replaceAll("[\\s()-]", "");
        if (!phone.matches("^(0[2-478]\\d{8}|1[38]00\\d{6}|13\\d{4}|\\+?61[2-478]\\d{8})$")) {
            throw NumbersOps.refuse("The contact number must be an Australian phone number (10 digits, or 13/1300/1800)");
        }
        s.contactPhone = phone.startsWith("+61") ? "0" + phone.substring(3) : (phone.startsWith("61") && phone.length() == 11 ? "0" + phone.substring(2) : phone);
        try {
            s.locId = IpndAddress.locId(s.locId);
        } catch (IllegalArgumentException e) {
            throw NumbersOps.refuse(e.getMessage());
        }
        if ((s.parts == null || s.parts.isEmpty()) && StringUtils.isBlank(s.rawAddress) && StringUtils.isBlank(s.formatted)) {
            throw NumbersOps.refuse("Pick a Carbon address, or type the address (OTW validates it against the national address file)");
        }
        if (s.locId == null && (s.parts == null || s.parts.isEmpty())) {
            s.locSource = null;
        } else if (s.locSource == null) {
            s.locSource = s.parts == null || s.parts.isEmpty() ? "manual" : "carbon";
        }
    }

    private IpndRow existingWithLocId(long domainId, String locId) {
        if (locId == null) {
            return null;
        }
        for (IpndRow l : store.ipndLocations()) {
            if (locId.equals(l.locId) && NumbersOps.same(ops.domainOfIpnd(l), domainId)) {
                return l;
            }
        }
        return null;
    }

    private void requireNumbersOf(long domainId, List<String> numbers, boolean admin) {
        for (String n : numbers) {
            DidRow d = store.didByNumber(n);
            if (d == null) {
                throw NumbersOps.refuse("Number " + n + " is not in Voice");
            }
            if (!admin && !NumbersOps.same(ops.domainOfDid(d), domainId)) {
                throw NumbersOps.refuse("Number " + n + " does not belong to this location's domain");
            }
        }
    }

    /** OTW's validation of the address (step 1 only, a write to the wizard, so it goes through the guard): the candidates it would confirm. */
    public Result<CarrierIpndCreated> validateAddress(Spec s) {
        validate(s);
        s.validateOnly = true;
        long provider = ops.defaultProvider(s.providerUuid);
        CarrierIpndCreate req = request(s);
        Write w = new Write("ipnd", "validate", "ipnd.validate", Collections.singletonList("ipnd:new"), "validate " + StringUtils.defaultIfBlank(req.expectedAddress, req.rawAddress), s.actor);
        Result<CarrierIpndCreated> r = ops.write(w, job -> {
            req.onStep = line -> jobs.step(job, line, "ok");
            return ops.numbers(provider).createIpnd(req);
        });
        return r.dryRun ? new Result<>(true, null, NumbersOps.DRY_RUN_MESSAGE + " OTW would receive: " + preview(req)) : r;
    }

    /** Creates the location at OTW (one wizard run), stores it with its LocID, gives it to the domain and optionally moves numbers to it. */
    public Result<IpndRow> create(Spec s, boolean admin) {
        validate(s);
        if (!s.allowDuplicate) {
            IpndRow dup = existingWithLocId(s.domainId, s.locId);
            if (dup != null) {
                throw NumbersOps.refuse("This domain already has a location at " + s.locId + ": " + dup.name + " (" + dup.address + "). Use it, or create anyway (allowduplicate=true)");
            }
        }
        requireNumbersOf(s.domainId, s.numbers, admin);
        long provider = ops.defaultProvider(s.providerUuid);
        CarrierIpndCreate req = request(s);
        List<String> keys = new ArrayList<>(Collections.singletonList("ipnd:new"));
        for (String n : s.numbers) {
            keys.add("did:" + n);
        }
        String uuid = UUID.randomUUID().toString();
        Write w = new Write("ipnd", uuid, "ipnd.create", keys, "create '" + s.name + "' at " + StringUtils.defaultIfBlank(req.expectedAddress, req.rawAddress) + ", locid="
                + StringUtils.defaultString(s.locId, "none") + " (" + StringUtils.defaultString(s.locSource, "-") + "), domain=" + s.domainId
                + (s.numbers.isEmpty() ? "" : ", numbers=" + String.join(",", s.numbers)), s.actor);
        Result<IpndRow> r = ops.write(w, job -> doCreate(job, provider, s, req, uuid));
        return r.dryRun ? new Result<>(true, null, NumbersOps.DRY_RUN_MESSAGE + " OTW would receive: " + preview(req)) : r;
    }

    private IpndRow doCreate(String job, long provider, Spec s, CarrierIpndCreate req, String uuid) {
        CarrierNumbers c = ops.numbers(provider);
        req.onStep = line -> jobs.step(job, line, "ok");
        CarrierIpndCreated made = c.createIpnd(req);
        jobs.vendorRef(job, made.carrierId);
        IpndRow row = store.upsertIpnd(provider, made.carrierId, StringUtils.defaultIfBlank(made.name, s.name), StringUtils.defaultIfBlank(made.confirmedAddress, req.expectedAddress), "",
                uuid == null ? UUID.randomUUID().toString() : uuid);
        try {
            store.setIpndLocId(row.id, s.locId, s.locSource, s.actor);
            assignments.assign(SubjectType.IPND_LOCATION, null, made.carrierId, s.domainId, false, Instant.now(), s.actor);
        } catch (RuntimeException e) {
            throw NumbersOps.refuse("The location was created at OTW (id " + made.carrierId + ") but could not be stored or assigned: " + e.getMessage() + ". Assign it by hand.");
        }
        history.record("ipnd", row.uuid, "VOICE.IPND.CREATE", "Emergency location " + made.carrierId + " '" + row.name + "' created at " + row.address
                + (s.locId == null ? " (no LocID)" : ", LocID " + s.locId + " (" + s.locSource + ")"), s.actor);
        try {
            row = refreshDetail(row, CallPriority.USER_READ);
        } catch (RuntimeException e) {
            jobs.step(job, "detail read failed (the sync retries): " + e.getMessage(), "warning");
        }
        if (!s.numbers.isEmpty()) {
            moveNumbers(job, c, row, s.numbers, s.actor);
        }
        return store.ipndByUuid(row.uuid);
    }

    /** Assigns the numbers at OTW in one post, then checks each reads back on the location. Returns the numbers that moved. */
    private List<String> moveNumbers(String job, CarrierNumbers c, IpndRow to, List<String> numbers, Long actor) {
        c.assignIpnd(to.carrierId, numbers);
        Set<String> now = new LinkedHashSet<>(c.ipndNumbers(to.carrierId));
        List<String> moved = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String n : numbers) {
            DidRow d = store.didByNumber(n);
            if (now.contains(n)) {
                moved.add(n);
                if (d != null) {
                    store.setDidIpnd(d.id, to.carrierId);
                    history.record("number", d.uuid, "VOICE.NUMBER.IPND", "Emergency location " + StringUtils.defaultString(d.ipndLocationId) + " -> " + to.carrierId + " (" + to.name + ")", actor);
                }
            } else {
                missing.add(n);
            }
        }
        jobs.step(job, "numbers on " + to.carrierId + ": " + moved + (missing.isEmpty() ? "" : "; not moved: " + missing), missing.isEmpty() ? "ok" : "failed");
        if (!missing.isEmpty()) {
            throw NumbersOps.refuse("OTW did not move " + missing + " to location " + to.carrierId + " (moved: " + moved + "); check the portal");
        }
        return moved;
    }

    /** Moves numbers to an existing location (the DID picker of the Emergency Locations page). */
    public Result<IpndRow> assign(IpndRow l, List<String> numbers, boolean admin, Long actor) {
        if (numbers == null || numbers.isEmpty()) {
            throw NumbersOps.refuse("Pick at least one number");
        }
        Long domain = ops.domainOfIpnd(l);
        if (domain == null && !admin) {
            throw NumbersOps.refuse("This location has no owner yet; an administrator must assign it first");
        }
        requireNumbersOf(domain == null ? -1 : domain, numbers, admin);
        List<String> keys = new ArrayList<>(Collections.singletonList("ipnd:" + l.carrierId));
        for (String n : numbers) {
            keys.add("did:" + n);
        }
        Write w = new Write("ipnd", l.uuid, "ipnd.assign", keys, "move " + String.join(",", numbers) + " to location " + l.carrierId, actor);
        return ops.write(w, job -> {
            moveNumbers(job, ops.numbers(l.providerId), l, numbers, actor);
            return store.ipndByUuid(l.uuid);
        });
    }

    // ---------------------------------------------------------------- replace ("edit") and delete

    /**
     * OTW has no edit: create the corrected location, move every number of the old one to it (each checked), then delete the old one. A failure
     * part-way leaves both locations, and the job lists the numbers that already moved.
     */
    public Result<IpndRow> replace(IpndRow old, Spec s, boolean admin) {
        validate(s);
        Long domain = ops.domainOfIpnd(old);
        if (domain == null) {
            throw NumbersOps.refuse("Assign the location to its customer's domain before replacing it");
        }
        s.domainId = domain;
        s.numbers = new ArrayList<>();
        CarrierIpndCreate req = request(s);
        Set<String> nums = new LinkedHashSet<>();
        for (DidRow d : store.didsAtIpnd(old.carrierId)) {
            nums.add(d.number);
        }
        List<String> keys = new ArrayList<>(Arrays.asList("ipnd:new", "ipnd:" + old.carrierId));
        for (String n : nums) {
            keys.add("did:" + n);
        }
        Write w = new Write("ipnd", old.uuid, "ipnd.replace", keys, "replace " + old.carrierId + " '" + old.name + "' with '" + s.name + "' at "
                + StringUtils.defaultIfBlank(req.expectedAddress, req.rawAddress) + ", locid=" + StringUtils.defaultString(s.locId, "none") + ", numbers=" + nums, s.actor);
        Result<IpndRow> r = ops.write(w, job -> {
            CarrierNumbers c = ops.numbers(old.providerId);
            Set<String> live = new LinkedHashSet<>(nums);
            live.addAll(c.ipndNumbers(old.carrierId));
            IpndRow made = doCreate(job, old.providerId, s, req, null);
            if (!live.isEmpty()) {
                moveNumbers(job, c, made, new ArrayList<>(live), s.actor);
            }
            List<String> left = c.ipndNumbers(old.carrierId);
            if (!left.isEmpty()) {
                throw NumbersOps.refuse("New location " + made.carrierId + " was created and the numbers moved, but " + left + " still use " + old.carrierId + "; it was not deleted");
            }
            c.deleteIpnd(old.carrierId);
            jobs.step(job, "old location " + old.carrierId + " deleted", "ok");
            endLocation(old, s.actor, "Replaced by " + made.carrierId + " (" + made.name + "); numbers moved: " + live);
            history.record("ipnd", made.uuid, "VOICE.IPND.REPLACE", "Replaces " + old.carrierId + " '" + old.name + "' (" + old.address + "); numbers moved: " + live, s.actor);
            return store.ipndByUuid(made.uuid);
        });
        return r.dryRun ? new Result<>(true, null, NumbersOps.DRY_RUN_MESSAGE + " OTW would receive: " + preview(req) + "; then move " + nums + " and delete " + old.carrierId) : r;
    }

    private void endLocation(IpndRow l, Long actor, String why) {
        store.removeIpnd(l.id);
        assignments.end(SubjectType.IPND_LOCATION, null, l.carrierId, Instant.now(), actor);
        history.record("ipnd", l.uuid, "VOICE.IPND.DELETE", why, actor);
    }

    /** Refused while any number uses the location (re-read live first). */
    public Result<Boolean> delete(IpndRow l, Long actor) {
        List<DidRow> cached = store.didsAtIpnd(l.carrierId);
        if (!cached.isEmpty()) {
            List<String> n = new ArrayList<>();
            for (DidRow d : cached) {
                n.add(d.number);
            }
            throw NumbersOps.refuse("Numbers still use this location: " + n + ". Move them first.");
        }
        Write w = new Write("ipnd", l.uuid, "ipnd.delete", Collections.singletonList("ipnd:" + l.carrierId), "delete location " + l.carrierId + " '" + l.name + "'", actor);
        return ops.write(w, job -> {
            CarrierNumbers c = ops.numbers(l.providerId);
            List<String> live = c.ipndNumbers(l.carrierId);
            if (!live.isEmpty()) {
                throw NumbersOps.refuse("OTW shows numbers on this location: " + live + ". Move them first.");
            }
            c.deleteIpnd(l.carrierId);
            jobs.step(job, "location deleted at OTW", "ok");
            endLocation(l, actor, "Emergency location " + l.carrierId + " '" + l.name + "' deleted");
            return Boolean.TRUE;
        });
    }

    // ---------------------------------------------------------------- LocID match (no OTW write)

    public IpndRow setLocId(IpndRow l, String locId, String source, Long actor) {
        String v;
        try {
            v = IpndAddress.locId(locId);
        } catch (IllegalArgumentException e) {
            throw NumbersOps.refuse(e.getMessage());
        }
        String src = v == null ? null : (StringUtils.isBlank(source) ? "manual" : source);
        if (src != null && !Arrays.asList("carbon", "manual", "import", "siteconnection").contains(src)) {
            throw NumbersOps.refuse("source is carbon, siteconnection, manual or import");
        }
        if ("siteconnection".equals(src)) {
            src = "carbon";
        }
        store.setIpndLocId(l.id, v, src, actor);
        history.record("ipnd", l.uuid, "VOICE.IPND.LOCID", "LocID " + StringUtils.defaultString(l.locId, "none") + " -> " + StringUtils.defaultString(v, "none")
                + (src == null ? "" : " (" + src + ")"), actor);
        return store.ipndByUuid(l.uuid);
    }

    // ---------------------------------------------------------------- bulk match (async, paced by the lookup budget)

    static ArrayNode candidatesJson(List<AddressCandidate> list) {
        ArrayNode a = MAPPER.createArrayNode();
        for (AddressCandidate c : list) {
            ObjectNode o = a.addObject();
            o.put("locid", c.locId);
            o.put("formatted", c.formatted);
            o.put("source", c.source);
            ObjectNode parts = o.putObject("parts");
            for (Map.Entry<String, String> e : c.parts.entrySet()) {
                parts.put(e.getKey(), e.getValue());
            }
        }
        return a;
    }

    /** The uuid of the running bulk-match job, or null. */
    public String runningMatch() {
        return matchJob;
    }

    /**
     * Starts the bulk match: each location without a LocID gets its OTW record read (when missing) and one Carbon search, paced by the lookup
     * budget (5 a minute by default: 30 locations take about 6 minutes). Exact matches are marked {@code auto} for one-click confirm, the rest
     * {@code pick} with their candidates. Nothing is written to OTW or Carbon, and no LocID is set until a person confirms.
     */
    public synchronized String startMatch(Long actor) {
        if (matchJob != null) {
            throw NumbersOps.refuse("A match is already running (job " + matchJob + ")");
        }
        if (lookup() == null) {
            throw NumbersOps.refuse("No Carbon address search is available; enter LocIDs by hand");
        }
        List<IpndRow> todo = new ArrayList<>();
        for (IpndRow l : store.ipndLocations()) {
            if (l.locId == null) {
                todo.add(l);
            }
        }
        String job = jobs.start("ipnd", "match", "ipnd.match", Mode.LIVE, "match " + todo.size() + " location(s) without a LocID to Carbon (read only)", actor);
        matchJob = job;
        if (matcher == null) {
            matcher = Executors.newSingleThreadExecutor(new NamedThreadFactory("VoiceIpndMatch"));
        }
        matcher.submit(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                runMatch(job, todo, actor);
            }
        });
        return job;
    }

    void runMatch(String job, List<IpndRow> todo, Long actor) {
        int auto = 0;
        int pick = 0;
        int none = 0;
        try {
            for (IpndRow l : todo) {
                IpndRow row = l;
                if (row.addressJson == null) {
                    try {
                        row = refreshDetail(row, CallPriority.LIST);
                    } catch (RuntimeException e) {
                        jobs.step(job, l.carrierId + ": OTW record unreadable: " + e.getMessage(), "warning");
                        continue;
                    }
                }
                Map<String, String> svc = service(row);
                String q = svc.isEmpty() ? row.address : IpndAddress.query(svc);
                Search s = null;
                for (int tries = 0; tries < 20; tries++) {
                    s = search(null, q);
                    if (!"busy".equals(s.state)) {
                        break;
                    }
                    Thread.sleep(Math.max(1, s.retryAfter) * 1000L);
                }
                if (s == null || !"carbon".equals(s.state)) {
                    jobs.step(job, l.carrierId + ": search unavailable" + (s == null ? "" : ": " + s.message), "warning");
                    continue;
                }
                String state = s.candidates.isEmpty() ? "none" : (IpndAddress.autoMatch(svc, s.candidates.get(0).parts) ? "auto" : "pick");
                store.setIpndMatch(row.id, state, MAPPER.writeValueAsString(candidatesJson(s.candidates)));
                if ("auto".equals(state)) {
                    auto++;
                } else if ("pick".equals(state)) {
                    pick++;
                } else {
                    none++;
                }
                jobs.step(job, l.carrierId + ": " + state + " (" + s.candidates.size() + " candidates)", "ok");
            }
            jobs.finish(job, JobState.COMPLETED, auto + " automatic, " + pick + " to pick, " + none + " with no candidate", null);
            history.record("ipnd", "match", "VOICE.IPND.MATCH", "Bulk LocID match: " + auto + " automatic, " + pick + " to pick, " + none + " with no candidate", actor);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            jobs.finish(job, JobState.FAILED, null, "interrupted");
        } catch (JsonProcessingException | RuntimeException e) {
            LOG.warn("Voice IPND bulk match failed: {}", e.getMessage());
            jobs.finish(job, JobState.FAILED, null, e instanceof CloudRuntimeException ? e.getMessage() : e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            matchJob = null;
        }
    }

    public void stop() {
        if (matcher != null) {
            matcher.shutdownNow();
        }
    }
}
