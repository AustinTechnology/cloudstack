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
package org.apache.cloudstack.voice.phones;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.LongFunction;
import java.util.function.Supplier;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.LimitService;
import org.apache.cloudstack.voice.spi.LimitType;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The deskphone actions (DESIGN 7.5, D9): add, change extension, move to another PBX, reprovision, reboot, remove. Everything goes through
 * the PBX's own {@code phone/*} API; RPS is the PBX's business. Reads (search, compatibility) run in every mode; a write is sent in
 * {@code live} mode and only recorded in the job in {@code dryrun}. Each action is a {@code voice_job} with a step per call.
 */
public class PhoneFlows {
    private static final Logger LOG = LogManager.getLogger(PhoneFlows.class);
    public static final String EVENT_ADD = "VOICE.PHONE.ADD";
    public static final String EVENT_UPDATE = "VOICE.PHONE.UPDATE";
    public static final String EVENT_MOVE = "VOICE.PHONE.MOVE";
    public static final String EVENT_REPROVISION = "VOICE.PHONE.REPROVISION";
    public static final String EVENT_REBOOT = "VOICE.PHONE.REBOOT";
    public static final String EVENT_REMOVE = "VOICE.PHONE.REMOVE";

    public static final String KIND_MOVE = "phone-move";
    static final String POWER_CYCLE = "Ask the user to power-cycle the phone; if it still comes back on the old PBX's settings, factory-reset it.";
    private static final long POLL_MS = 15_000L;

    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    public static class Result {
        public final String message;
        public final String jobUuid;
        public final String phoneUuid;

        Result(String message, String jobUuid, String phoneUuid) {
            this.message = message;
            this.jobUuid = jobUuid;
            this.phoneUuid = phoneUuid;
        }
    }

    private final PhoneRow.Store store;
    private final LongFunction<YeastarPhones> pbxes;
    private final LongFunction<Long> domainOfPbx;
    private final WriteGuard guard;
    private final JobService jobs;
    private final HistoryService history;
    private final LimitService limits;
    private final Clock clock;
    private final Supplier<Integer> moveWaitMinutes;
    private final Supplier<Integer> jobTimeoutSeconds;
    private final Sleeper sleeper;

    public PhoneFlows(PhoneRow.Store store, LongFunction<YeastarPhones> pbxes, LongFunction<Long> domainOfPbx, WriteGuard guard, JobService jobs, HistoryService history, LimitService limits,
            Clock clock, Supplier<Integer> moveWaitMinutes, Supplier<Integer> jobTimeoutSeconds, Sleeper sleeper) {
        this.store = store;
        this.pbxes = pbxes;
        this.domainOfPbx = domainOfPbx;
        this.guard = guard;
        this.jobs = jobs;
        this.history = history;
        this.limits = limits;
        this.clock = clock;
        this.moveWaitMinutes = moveWaitMinutes;
        this.jobTimeoutSeconds = jobTimeoutSeconds;
        this.sleeper = sleeper;
    }

    // ---------------------------------------------------------------- helpers

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private ServerApiException failed(String job, String message) {
        jobs.finish(job, JobState.FAILED, null, message);
        return refuse(message);
    }

    /** A PBX read inside a job: a vendor failure fails the job with the PBX's own message. */
    private <T> T read(String job, String step, Supplier<T> call) {
        try {
            T v = call.get();
            jobs.step(job, step, "ok");
            return v;
        } catch (ServerApiException e) {
            throw e;
        } catch (RuntimeException e) {
            jobs.step(job, step, "failed");
            throw failed(job, YeastarPhones.message(e));
        }
    }

    /** A PBX write: sent when {@code send}, otherwise recorded with its payload. A vendor failure fails the job. */
    private void write(String job, boolean send, String step, String payload, Runnable call, String hint) {
        if (!send) {
            jobs.step(job, step, "dryrun, not sent: " + payload);
            return;
        }
        try {
            call.run();
            jobs.step(job, step, "ok");
        } catch (RuntimeException e) {
            jobs.step(job, step, "failed");
            throw failed(job, YeastarPhones.message(e) + (hint == null ? "" : " " + hint));
        }
    }

    private static String macOf(String text) {
        String mac = YeastarPhones.normalizeMac(text);
        if (mac == null) {
            throw refuse("Not a MAC address: " + text);
        }
        return mac;
    }

    private static String method(String m) {
        String v = StringUtils.isBlank(m) ? "rps" : m.trim().toLowerCase(Locale.ROOT);
        if (!"rps".equals(v) && !"rps_fqdn".equals(v)) {
            throw refuse("The provisioning method must be rps or rps_fqdn (the PBX registers the phone in RPS itself)");
        }
        return v;
    }

    private static String pick(List<String> offered, String wanted) {
        for (String o : offered) {
            if (o.equalsIgnoreCase(wanted)) {
                return o;
            }
        }
        return null;
    }

    private static String template(List<String> offered, String wanted, String preferred) {
        String t = StringUtils.isNotBlank(wanted) ? pick(offered, wanted) : pick(offered, preferred);
        if (t != null || StringUtils.isNotBlank(wanted)) {
            return t;
        }
        for (String o : offered) {
            if (o.startsWith("YSDP_")) {
                return o;
            }
        }
        return offered.isEmpty() ? null : offered.get(0);
    }

    private Mode mode() {
        return guard.mode(Area.PHONES);
    }

    private String start(String phoneUuid, String kind, String request, Long userId) {
        return jobs.start("phone", phoneUuid, kind, mode(), request, userId);
    }

    private Instant now() {
        return clock.instant();
    }

    private YeastarPhones.PhoneRec onPbx(String job, YeastarPhones pbx, PhoneRow p, String step) {
        YeastarPhones.PhoneRec rec = read(job, step, () -> pbx.findByMac(p.mac));
        if (rec == null) {
            throw failed(job, "The PBX does not list this phone any more. Wait for the next inventory poll, or add it again.");
        }
        return rec;
    }

    private PhoneRow requireOnPbx(PhoneRow p) {
        if (p == null || PhoneRow.REMOVED.equals(p.state)) {
            throw refuse("Phone not found");
        }
        if (p.pbxId == null) {
            throw refuse("This phone is not on a PBX (a move failed half way). Use Add to PBX.");
        }
        return p;
    }

    // ---------------------------------------------------------------- add

    public Result add(long pbxId, String macText, String modelText, String extNumber, String methodText, String templateText, Long userId) {
        String mac = macOf(macText);
        String method = method(methodText);
        if (StringUtils.isBlank(modelText) || StringUtils.isBlank(extNumber)) {
            throw refuse("Give the phone model and the extension");
        }
        PhoneRow existing = store.byMac(mac);
        if (existing != null && existing.pbxId != null && !PhoneRow.REMOVED.equals(existing.state)) {
            throw refuse("This MAC is already on a PBX (see the Deskphones list). Use Move to another PBX.");
        }
        WriteGuard.Verdict verdict = guard.check(Area.PHONES, List.of(mac));
        Long domain = domainOfPbx.apply(pbxId);
        Supplier<Result> run = () -> doAdd(pbxId, mac, modelText.trim(), extNumber.trim(), method, templateText, existing, verdict == WriteGuard.Verdict.SEND, userId);
        return domain == null ? run.get() : limits.checkedCreate(domain, LimitType.PHONES, 1, run);
    }

    private Result doAdd(long pbxId, String mac, String modelText, String ext, String method, String templateText, PhoneRow existing, boolean send, Long userId) {
        String uuid = existing != null ? existing.uuid : UUID.randomUUID().toString();
        String job = start(uuid, "phone-add", "{\"mac\":\"" + mac + "\",\"model\":\"" + modelText + "\",\"extension\":\"" + ext + "\",\"method\":\"" + method + "\"}", userId);
        YeastarPhones pbx = read(job, "connect to the PBX", () -> pbxes.apply(pbxId));
        String model = pick(read(job, "phone/models", pbx::models), modelText);
        if (model == null) {
            throw failed(job, "This PBX does not list the model " + modelText + " for Yealink (auto_provisioning/compatibility).");
        }
        List<String> methods = read(job, "autop methods for " + model, () -> pbx.methods(model));
        if (pick(methods, method) == null) {
            throw failed(job, "This PBX does not offer " + method + " provisioning for " + model + " (it offers " + String.join(", ", methods) + "). Check the PBX's RPS/licence settings.");
        }
        String tpl = template(read(job, "templates for " + model, () -> pbx.templates(model)), templateText, null);
        if (tpl == null) {
            throw failed(job, StringUtils.isBlank(templateText) ? "This PBX has no provisioning template for " + model : "This PBX has no template named " + templateText + " for " + model);
        }
        Long extId = read(job, "extension " + ext, () -> pbx.extensionId(ext));
        if (extId == null) {
            throw failed(job, "Extension " + ext + " does not exist on this PBX");
        }
        if (read(job, "phone/search " + mac, () -> pbx.findByMac(mac)) != null) {
            throw failed(job, "This PBX already has the MAC " + mac + " in its phone list. Wait for the next inventory poll.");
        }
        write(job, send, "phone/batchcreate", YeastarPhones.createPayload(model, tpl, method, mac, extId), () -> pbx.batchCreate(model, tpl, method, mac, extId),
                "If the message mentions RPS, the MAC belongs to another RPS account: release it in YMCS (needs the MAC and serial number; 20 per day) and add it again.");
        if (!send) {
            jobs.finish(job, JobState.COMPLETED, "Dry run: nothing was sent to the PBX (voice.phones.mode=dryrun)", null);
            return new Result("Dry run: the phone was not added (voice.phones.mode=dryrun). The job shows the call that would be sent.", job, uuid);
        }
        YeastarPhones.PhoneRec rec = null;
        try {
            rec = pbx.findByMac(mac);
        } catch (RuntimeException e) {
            jobs.step(job, "phone/search after create", "failed: the next poll will fill in the details");
        }
        PhoneRow p = existing != null ? existing : new PhoneRow();
        p.uuid = uuid;
        p.mac = mac;
        p.model = model;
        p.templateName = tpl;
        p.pbxId = pbxId;
        p.pbxPhoneId = rec == null ? null : rec.id;
        p.extNumber = ext;
        p.extName = rec == null ? null : rec.extName;
        p.firmware = rec == null ? p.firmware : rec.firmware;
        p.method = method;
        p.regStatus = rec == null || rec.status == null ? "Unregistered" : rec.status;
        p.state = PhoneRow.ACTIVE;
        p.missedPolls = 0;
        p.lastSeen = now();
        p.removed = null;
        if (existing == null) {
            p.firstSeen = now();
            store.insert(p);
        } else {
            store.update(p);
        }
        history.record("phone", uuid, EVENT_ADD, "Added to PBX #" + pbxId + " as extension " + ext + " (" + model + ", " + method + ")", userId);
        jobs.finish(job, JobState.COMPLETED, "Added " + mac + " to the PBX as extension " + ext, null);
        return new Result("Added " + mac + " as extension " + ext + ". The phone registers when it next boots or is reprovisioned.", job, uuid);
    }

    // ---------------------------------------------------------------- same-PBX actions

    public Result changeExtension(PhoneRow phone, String extText, boolean reboot, Long userId) {
        PhoneRow p = requireOnPbx(phone);
        if (StringUtils.isBlank(extText)) {
            throw refuse("Give the new extension");
        }
        String ext = extText.trim();
        boolean send = guard.check(Area.PHONES, List.of(p.mac)) == WriteGuard.Verdict.SEND;
        String job = start(p.uuid, "phone-ext", "{\"mac\":\"" + p.mac + "\",\"extension\":\"" + ext + "\",\"reboot\":" + reboot + "}", userId);
        YeastarPhones pbx = read(job, "connect to the PBX", () -> pbxes.apply(p.pbxId));
        YeastarPhones.PhoneRec rec = onPbx(job, pbx, p, "phone/search " + p.mac);
        if (ext.equals(rec.extNumber)) {
            throw failed(job, "The phone is already on extension " + ext);
        }
        Long extId = read(job, "extension " + ext, () -> pbx.extensionId(ext));
        if (extId == null) {
            throw failed(job, "Extension " + ext + " does not exist on this PBX");
        }
        write(job, send, "phone/batchupdate", YeastarPhones.updatePayload(rec.id, p.mac, extId), () -> pbx.batchUpdate(rec.id, p.mac, extId), null);
        write(job, send, "phone/batchreprovision", YeastarPhones.idsPayload(rec.id), () -> pbx.batchReprovision(rec.id), null);
        if (reboot) {
            write(job, send, "phone/batchreboot", YeastarPhones.idsPayload(rec.id), () -> pbx.batchReboot(rec.id), null);
        }
        if (!send) {
            jobs.finish(job, JobState.COMPLETED, "Dry run: nothing was sent to the PBX (voice.phones.mode=dryrun)", null);
            return new Result("Dry run: the extension was not changed (voice.phones.mode=dryrun).", job, p.uuid);
        }
        String old = p.extNumber;
        p.extNumber = ext;
        p.extName = null;
        p.pbxPhoneId = rec.id;
        store.update(p);
        history.record("phone", p.uuid, EVENT_UPDATE, "Extension " + (old == null ? "none" : old) + " -> " + ext + (reboot ? " (reprovisioned and rebooted)" : " (reprovisioned)"), userId);
        jobs.finish(job, JobState.COMPLETED, "Extension changed to " + ext, null);
        return new Result("Extension changed to " + ext + " and the phone was told to reprovision.", job, p.uuid);
    }

    public Result reprovision(PhoneRow p, Long userId) {
        return simple(p, "phone-reprovision", "phone/batchreprovision", EVENT_REPROVISION, "Reprovision requested", userId);
    }

    public Result reboot(PhoneRow p, Long userId) {
        return simple(p, "phone-reboot", "phone/batchreboot", EVENT_REBOOT, "Reboot requested", userId);
    }

    private Result simple(PhoneRow phone, String kind, String endpoint, String event, String done, Long userId) {
        PhoneRow p = requireOnPbx(phone);
        boolean send = guard.check(Area.PHONES, List.of(p.mac)) == WriteGuard.Verdict.SEND;
        String job = start(p.uuid, kind, "{\"mac\":\"" + p.mac + "\"}", userId);
        YeastarPhones pbx = read(job, "connect to the PBX", () -> pbxes.apply(p.pbxId));
        YeastarPhones.PhoneRec rec = onPbx(job, pbx, p, "phone/search " + p.mac);
        write(job, send, endpoint, YeastarPhones.idsPayload(rec.id), () -> {
            if (endpoint.endsWith("reprovision")) {
                pbx.batchReprovision(rec.id);
            } else {
                pbx.batchReboot(rec.id);
            }
        }, null);
        if (!send) {
            jobs.finish(job, JobState.COMPLETED, "Dry run: nothing was sent to the PBX (voice.phones.mode=dryrun)", null);
            return new Result("Dry run: nothing was sent (voice.phones.mode=dryrun).", job, p.uuid);
        }
        history.record("phone", p.uuid, event, done, userId);
        jobs.finish(job, JobState.COMPLETED, done, null);
        return new Result(done + ".", job, p.uuid);
    }

    public Result remove(PhoneRow phone, String confirmation, Long userId) {
        PhoneRow p = requireOnPbx(phone);
        if (!p.mac.equalsIgnoreCase(YeastarPhones.normalizeMac(confirmation) == null ? "" : YeastarPhones.normalizeMac(confirmation))) {
            throw refuse("Type the phone's MAC address to confirm the removal");
        }
        boolean send = guard.check(Area.PHONES, List.of(p.mac)) == WriteGuard.Verdict.SEND;
        String job = start(p.uuid, "phone-remove", "{\"mac\":\"" + p.mac + "\"}", userId);
        YeastarPhones pbx = read(job, "connect to the PBX", () -> pbxes.apply(p.pbxId));
        YeastarPhones.PhoneRec rec = read(job, "phone/search " + p.mac, () -> pbx.findByMac(p.mac));
        if (rec != null) {
            write(job, send, "phone/batchdelete", YeastarPhones.idsPayload(rec.id), () -> pbx.batchDelete(rec.id), null);
        } else {
            jobs.step(job, "phone/batchdelete", "skipped: the PBX no longer lists the phone");
        }
        if (!send) {
            jobs.finish(job, JobState.COMPLETED, "Dry run: nothing was sent to the PBX (voice.phones.mode=dryrun)", null);
            return new Result("Dry run: the phone was not removed (voice.phones.mode=dryrun).", job, p.uuid);
        }
        p.state = PhoneRow.REMOVED;
        p.removed = now();
        store.update(p);
        history.record("phone", p.uuid, EVENT_REMOVE, "Removed from PBX #" + p.pbxId, userId);
        jobs.finish(job, JobState.COMPLETED, "Removed " + p.mac + " from the PBX", null);
        return new Result("Removed " + p.mac + " from the PBX.", job, p.uuid);
    }

    // ---------------------------------------------------------------- move

    /**
     * Move A to B (D9 ordering): read on A, optional reboot via A (the last moment any PBX can reach the phone), delete on A, create on B, then
     * wait for B to list the MAC as Registered. The wait is bounded here by {@code voice.job.timeout.seconds}; after that the job stays
     * {@code Running} and {@link #refreshMove} / {@link #settleMoves} finish it, up to {@code voice.phones.move.wait.minutes}.
     */
    public Result move(PhoneRow phone, long toPbxId, String extText, String methodText, boolean reboot, Long userId) {
        PhoneRow p = requireOnPbx(phone);
        if (p.pbxId == toPbxId) {
            throw refuse("The phone is already on that PBX. Use Change extension.");
        }
        if (StringUtils.isBlank(extText)) {
            throw refuse("Give the extension the phone gets on the new PBX");
        }
        String ext = extText.trim();
        String method = method(methodText);
        boolean send = guard.check(Area.PHONES, List.of(p.mac)) == WriteGuard.Verdict.SEND;
        Long from = domainOfPbx.apply(p.pbxId);
        Long to = domainOfPbx.apply(toPbxId);
        if (to != null && !to.equals(from)) {
            limits.check(to, LimitType.PHONES, 1);
        }
        final long fromPbx = p.pbxId;
        String job = start(p.uuid, KIND_MOVE, "{\"mac\":\"" + p.mac + "\",\"from\":" + fromPbx + ",\"to\":" + toPbxId + ",\"extension\":\"" + ext + "\",\"method\":\"" + method + "\",\"reboot\":" + reboot + "}",
                userId);
        YeastarPhones a = read(job, "connect to the old PBX", () -> pbxes.apply(fromPbx));
        YeastarPhones b = read(job, "connect to the new PBX", () -> pbxes.apply(toPbxId));
        // 1. read the phone on A; refuse when B cannot take it
        YeastarPhones.PhoneRec recA = onPbx(job, a, p, "read the phone on the old PBX");
        String model = recA.model != null ? recA.model : p.model;
        String modelOnB = model == null ? null : pick(read(job, "models on the new PBX", b::models), model);
        if (modelOnB == null) {
            throw failed(job, "The new PBX does not list the model " + model + " for Yealink, so it cannot take this phone.");
        }
        List<String> methods = read(job, "autop methods on the new PBX", () -> b.methods(modelOnB));
        if (pick(methods, method) == null) {
            throw failed(job, "The new PBX does not offer " + method + " provisioning for " + modelOnB + " (it offers " + String.join(", ", methods) + ").");
        }
        String tpl = template(read(job, "templates on the new PBX", () -> b.templates(modelOnB)), null, recA.template);
        if (tpl == null) {
            throw failed(job, "The new PBX has no provisioning template for " + modelOnB);
        }
        Long extId = read(job, "extension " + ext + " on the new PBX", () -> b.extensionId(ext));
        if (extId == null) {
            throw failed(job, "Extension " + ext + " does not exist on the new PBX");
        }
        if (read(job, "phone/search on the new PBX", () -> b.findByMac(p.mac)) != null) {
            throw failed(job, "The new PBX already lists this MAC.");
        }
        // 2. reboot through A, best effort: an offline phone cannot be rebooted and must not block the move
        if (reboot) {
            if (!send) {
                jobs.step(job, "phone/batchreboot on the old PBX", "dryrun, not sent: " + YeastarPhones.idsPayload(recA.id));
            } else {
                try {
                    a.batchReboot(recA.id);
                    jobs.step(job, "phone/batchreboot on the old PBX", "ok");
                } catch (RuntimeException e) {
                    jobs.step(job, "phone/batchreboot on the old PBX", "failed, continuing: " + YeastarPhones.message(e));
                }
            }
        }
        // 3. delete on A (frees the MAC in RPS, to be confirmed on a real phone)
        write(job, send, "phone/batchdelete on the old PBX", YeastarPhones.idsPayload(recA.id), () -> a.batchDelete(recA.id), null);
        if (send) {
            p.pbxId = null;
            p.pbxPhoneId = null;
            p.extNumber = null;
            p.extName = null;
            p.regStatus = "Unassigned";
            store.update(p);
        }
        // 4. create on B
        String hint = "The phone was removed from the old PBX and is on no PBX now: fix the cause and use Add to PBX on the new one. "
                + "If the message mentions RPS, release the MAC in YMCS first (needs the MAC and serial number; 20 per day).";
        write(job, send, "phone/batchcreate on the new PBX", YeastarPhones.createPayload(modelOnB, tpl, method, p.mac, extId), () -> b.batchCreate(modelOnB, tpl, method, p.mac, extId), hint);
        if (!send) {
            jobs.finish(job, JobState.COMPLETED, "Dry run: nothing was sent to either PBX (voice.phones.mode=dryrun)", null);
            return new Result("Dry run: the phone was not moved (voice.phones.mode=dryrun). The job shows the calls that would be sent.", job, p.uuid);
        }
        p.pbxId = toPbxId;
        p.model = modelOnB;
        p.templateName = tpl;
        p.extNumber = ext;
        p.method = method;
        p.regStatus = "Unregistered";
        p.state = PhoneRow.ACTIVE;
        p.missedPolls = 0;
        p.lastSeen = now();
        store.update(p);
        history.record("phone", p.uuid, EVENT_MOVE, "Moved from PBX #" + fromPbx + " to PBX #" + toPbxId + " as extension " + ext + "; waiting for it to register", userId);
        // 5. wait for B to show the phone Registered
        long deadline = clock.millis() + 1000L * Math.max(0, jobTimeoutSeconds.get());
        while (true) {
            YeastarPhones.PhoneRec rec = null;
            try {
                rec = b.findByMac(p.mac);
            } catch (RuntimeException e) {
                jobs.step(job, "phone/search on the new PBX", "failed: " + YeastarPhones.message(e));
            }
            if (rec != null) {
                p.pbxPhoneId = rec.id;
                if (rec.registered()) {
                    p.regStatus = rec.status;
                    p.extName = rec.extName;
                    p.firmware = rec.firmware != null ? rec.firmware : p.firmware;
                    store.update(p);
                    return completeMove(job, p);
                }
                store.update(p);
            }
            if (clock.millis() >= deadline) {
                break;
            }
            try {
                sleeper.sleep(Math.min(POLL_MS, Math.max(0, deadline - clock.millis())));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        jobs.step(job, "waiting for the phone to register on the new PBX", "up to " + moveWaitMinutes.get() + " minutes");
        return new Result("The phone is on the new PBX but has not registered yet. Power-cycle it if it does not appear within a few minutes; the job completes when it does ("
                + moveWaitMinutes.get() + " minute limit). " + POWER_CYCLE, job, p.uuid);
    }

    private Result completeMove(String job, PhoneRow p) {
        jobs.step(job, "registered on the new PBX", "ok");
        history.record("phone", p.uuid, EVENT_MOVE, "Registered on PBX #" + p.pbxId + " as extension " + p.extNumber, null);
        jobs.finish(job, JobState.COMPLETED, "The phone registered on the new PBX as extension " + p.extNumber, null);
        return new Result("The phone registered on the new PBX.", job, p.uuid);
    }

    private void settle(PhoneRow.PendingMove pm, PhoneRow p, boolean registered) {
        if (registered) {
            completeMove(pm.jobUuid, p);
        } else if ("Running".equals(pm.state) && now().isAfter(pm.started.plus(Duration.ofMinutes(Math.max(1, moveWaitMinutes.get()))))) {
            history.record("phone", p.uuid, EVENT_MOVE, "Did not register on PBX #" + p.pbxId + " within " + moveWaitMinutes.get() + " minutes", null);
            jobs.step(pm.jobUuid, "waiting for the phone to register on the new PBX", "timed out");
            jobs.finish(pm.jobUuid, JobState.TIMED_OUT, null, "The phone did not register on the new PBX within " + moveWaitMinutes.get() + " minutes. " + POWER_CYCLE);
        }
    }

    /** After an inventory poll of a PBX: finishes the move jobs whose phone now shows Registered there, and times out the old ones. */
    public void settleMoves(long pbxId) {
        for (PhoneRow.PendingMove pm : store.pendingMoves(now().minus(Duration.ofDays(1)))) {
            PhoneRow p = store.byUuid(pm.phoneUuid);
            if (p == null || p.pbxId == null || p.pbxId != pbxId) {
                continue;
            }
            settle(pm, p, "Registered".equalsIgnoreCase(p.regStatus));
        }
    }

    /** Re-reads one move job from the PBX (the History/Jobs tab calls this for unfinished jobs). Never throws. */
    public void refreshMove(String jobUuid) {
        try {
            PhoneRow.PendingMove pm = store.pendingMove(jobUuid);
            if (pm == null || !("Running".equals(pm.state) || "TimedOut".equals(pm.state))) {
                return;
            }
            PhoneRow p = store.byUuid(pm.phoneUuid);
            if (p == null || p.pbxId == null) {
                return;
            }
            YeastarPhones.PhoneRec rec = pbxes.apply(p.pbxId).findByMac(p.mac);
            boolean registered = rec != null && rec.registered();
            if (registered) {
                p.regStatus = rec.status;
                p.extNumber = rec.extNumber != null ? rec.extNumber : p.extNumber;
                p.extName = rec.extName;
                p.pbxPhoneId = rec.id;
                store.update(p);
            }
            settle(pm, p, registered);
        } catch (RuntimeException e) {
            LOG.debug("Move job {} not refreshed: {}", jobUuid, e.getMessage());
        }
    }
}
