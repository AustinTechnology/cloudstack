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
package org.apache.cloudstack.voice.pbx;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.Destination;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.OwnerRef;
import org.apache.cloudstack.voice.spi.TrunkCreated;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.TrunkSpec;
import org.apache.cloudstack.voice.spi.VoiceNumberService;
import org.apache.cloudstack.voice.spi.VoiceTrunkService;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.cloudstack.voice.yeastar.YeastarException;
import org.apache.cloudstack.voice.yeastar.YeastarReads;
import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The {@code setupVoicePbx} and {@code configureVoicePbx} job steps (DESIGN 7.1). Every step is recorded in {@code voice_job}, reads before it
 * writes (so a run can be repeated: objects are matched by name or number), and a failed setup is resumed by running it again: the stored
 * state tells which steps are done. {@code voice.pbx.mode} gates every write through {@link WriteGuard}; in {@code dryrun} each write is
 * recorded as "dryrun: would ..." and nothing is sent. The activation code is a parameter of one call and is never stored or logged.
 */
public class PbxSetupFlow {
    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    /** Waits and poll gaps, in milliseconds. */
    public static class Timing {
        public long vmWait = 20 * 60_000L;
        public long portWait = 10 * 60_000L;
        public long rebootSettle = 60_000L;
        public long rebootWait = 10 * 60_000L;
        public long apiRetryGap = 30_000L;
        public long trunkWait = 2 * 60_000L;
        public long poll = 10_000L;
        /** The PSE's own timezone label (voice.pbx.timezone); read when the setup runs. */
        public java.util.function.Supplier<String> timezone = VoiceConfig.PbxTimezone::value;
    }

    public static class Outcome {
        public boolean ok;
        public String message;
        public final List<String> warnings = new ArrayList<>();
    }

    static final String MIN_FIRMWARE = "83.24.0.30";
    static final String CARRIER_HOST = "sip.netsip.net.au";
    static final int CARRIER_PORT = 5060;
    static final String CODECS = "ulaw,alaw";
    static final String INBOUND_ROUTE = PseApi.pseName("NetSIP_Inbound");
    static final String OUTBOUND_ROUTE = PseApi.pseName("NetSIP_Outbound");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final PbxRepo repo;
    private final PseGateway pse;
    private final VmGateway vms;
    private final JobService jobs;
    private final WriteGuard guard;
    private final HistoryService history;
    private final VoiceTrunkService trunks;
    private final VoiceNumberService numbers;
    private final Supplier<Long> providerId;
    private final LongSupplier clock;
    private final Sleeper sleeper;
    private final Timing timing;

    String timezone() {
        return timing.timezone.get();
    }

    public PbxSetupFlow(PbxRepo repo, PseGateway pse, VmGateway vms, JobService jobs, WriteGuard guard, HistoryService history, VoiceTrunkService trunks,
            VoiceNumberService numbers, Supplier<Long> providerId, LongSupplier clock, Sleeper sleeper, Timing timing) {
        this.repo = repo;
        this.pse = pse;
        this.vms = vms;
        this.jobs = jobs;
        this.guard = guard;
        this.history = history;
        this.trunks = trunks;
        this.numbers = numbers;
        this.providerId = providerId;
        this.clock = clock;
        this.sleeper = sleeper;
        this.timing = timing;
    }

    /** Thrown to end a run with a message for the administrator. */
    static class Stop extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Stop(String message) {
            super(message);
        }
    }

    private final class Run {
        final PbxRow pbx;
        final String job;
        final Long actor;
        final long domainId;
        boolean dry;
        boolean activatedNow;
        /** The password of a trunk this run created, held in memory for the one PBX call that needs it. */
        String newTrunkPassword;
        final Outcome out = new Outcome();
        int created;
        int existing;

        Run(PbxRow pbx, String job, Long actor, long domainId) {
            this.pbx = pbx;
            this.job = job;
            this.actor = actor;
            this.domainId = domainId;
        }

        void step(String step, String state) {
            jobs.step(job, step, state);
        }
    }

    public static String guardKey(PbxRow pbx) {
        return "pbx:" + pbx.name;
    }

    // ---------------------------------------------------------------- entry points

    /** Steps 1 to 9. {@code activationCode} may be null when the PSE was already activated by an earlier attempt. */
    public Outcome setup(String pbxUuid, String activationCode, PbxSpec spec, long domainId, String jobUuid, Long actor, String ipOverride) {
        PbxRow pbx = repo.find(pbxUuid);
        Run run = new Run(pbx, jobUuid, actor, domainId);
        try {
            run.dry = guard.check(Area.PBX, Collections.singletonList(guardKey(pbx))) == WriteGuard.Verdict.RECORD_ONLY;
            checkNumbersOwned(run, spec);
            if (!PbxRow.COMPLETED.equals(pbx.setupState)) {
                repo.setSetupState(pbxUuid, PbxRow.RUNNING);
            }
            if (!pbx.hasApiCredentials) {
                waitForEndpoint(run, ipOverride);
                activate(run, activationCode, spec);
                if (run.dry) {
                    return finish(run, "Dry run: the PSE would be activated and configured; nothing was sent. Set voice.pbx.mode=live to do it.");
                }
            }
            waitForApi(run);
            configure(run, spec);
            return finish(run, summary(run));
        } catch (Stop e) {
            return fail(run, e.getMessage(), true);
        } catch (YeastarException | UnsupportedOperationException e) {
            return fail(run, e.getMessage(), true);
        } catch (RuntimeException e) {
            return fail(run, e.getClass().getSimpleName() + ": " + e.getMessage(), true);
        }
    }

    /** Steps 4 to 9 on a PBX that is already set up (a new one, or an existing PSE registered read-only). */
    public Outcome configure(String pbxUuid, PbxSpec spec, long domainId, String jobUuid, Long actor) {
        PbxRow pbx = repo.find(pbxUuid);
        Run run = new Run(pbx, jobUuid, actor, domainId);
        try {
            if (!pbx.hasApiCredentials) {
                throw new Stop("This PBX has no API credentials. Register them (updateVoicePbx) or finish setupVoicePbx first.");
            }
            run.dry = guard.check(Area.PBX, Collections.singletonList(guardKey(pbx))) == WriteGuard.Verdict.RECORD_ONLY;
            checkNumbersOwned(run, spec);
            configure(run, spec);
            return finish(run, summary(run));
        } catch (Stop | YeastarException | UnsupportedOperationException e) {
            return fail(run, e.getMessage(), false);
        } catch (RuntimeException e) {
            return fail(run, e.getClass().getSimpleName() + ": " + e.getMessage(), false);
        }
    }

    private String summary(Run run) {
        String s = (run.dry ? "Dry run: " : "") + run.created + (run.dry ? " object(s) would be created, " : " object(s) created, ") + run.existing + " already present.";
        return run.out.warnings.isEmpty() ? s : s + " Warnings: " + String.join("; ", run.out.warnings);
    }

    private Outcome finish(Run run, String message) {
        run.out.ok = true;
        run.out.message = message;
        jobs.finish(run.job, JobState.COMPLETED, message, null);
        history.record("pbx", run.pbx.uuid, "VOICE.PBX.JOB", message, run.actor);
        return run.out;
    }

    private Outcome fail(Run run, String message, boolean markSetupFailed) {
        run.out.ok = false;
        run.out.message = message;
        if (markSetupFailed && !PbxRow.COMPLETED.equals(repo.find(run.pbx.uuid).setupState)) {
            repo.setSetupState(run.pbx.uuid, PbxRow.FAILED);
        }
        jobs.finish(run.job, JobState.FAILED, null, message);
        history.record("pbx", run.pbx.uuid, "VOICE.PBX.JOB", "Failed: " + message, run.actor);
        return run.out;
    }

    // ---------------------------------------------------------------- waiting

    private boolean waitFor(long limitMs, BooleanSupplier done) {
        long end = clock.getAsLong() + limitMs;
        while (true) {
            if (done.getAsBoolean()) {
                return true;
            }
            if (clock.getAsLong() >= end) {
                return false;
            }
            pause(timing.poll);
        }
    }

    private void pause(long ms) {
        try {
            sleeper.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Stop("Interrupted");
        }
    }

    // ---------------------------------------------------------------- 1: the VM and the port

    private void waitForEndpoint(Run run, String ipOverride) {
        run.step("vm-ready", "waiting for the VM to run and get an address");
        final String[] ip = new String[1];
        // a resumed setup has no CloudStack address to offer (or the VM is not ours to ask): the address stored on the first run is the fallback
        final String storedHost = run.pbx.baseUrl == null ? null : YeastarPseGateway.hostPort(run.pbx.baseUrl)[0];
        boolean ok = waitFor(timing.vmWait, () -> {
            VmGateway.Vm vm = run.pbx.vmUuid == null ? null : vms.find(run.pbx.vmUuid);
            if (run.pbx.vmUuid != null && vm == null) {
                throw new Stop("The VM of this PBX no longer exists");
            }
            if (vm != null && vm.running()) {
                ip[0] = StringUtils.defaultIfBlank(StringUtils.defaultIfBlank(ipOverride, vm.ipAddress), storedHost);
            } else if (vm == null) {
                ip[0] = StringUtils.defaultIfBlank(ipOverride, storedHost);
            }
            return ip[0] != null && (vm == null || vm.running());
        });
        if (!ok) {
            throw new Stop("The VM did not reach Running with an IP address in " + timing.vmWait / 60_000 + " minutes");
        }
        String host = ip[0];
        int port = 8088;
        run.step("vm-ready", "VM running at " + host);
        run.step("port-open", "waiting for https://" + host + ":" + port);
        final String[] pin = {run.pbx.tlsSha256};
        boolean up = waitFor(timing.portWait, () -> {
            if (pin[0] != null) {
                return pse.answers(host, port, pin[0]);
            }
            try {
                pin[0] = pse.fingerprint(host, port);
                return true;
            } catch (java.io.IOException e) {
                return false;
            }
        });
        if (!up) {
            throw new Stop("https://" + host + ":" + port + " did not answer in " + timing.portWait / 60_000 + " minutes");
        }
        repo.setEndpoint(run.pbx.uuid, "https://" + host + ":" + port, pin[0]);
        run.pbx.baseUrl = "https://" + host + ":" + port;
        run.pbx.tlsSha256 = pin[0];
        run.step("port-open", "answering; certificate pinned (trust on first use) " + pin[0].substring(0, 12) + "...");
    }

    // ---------------------------------------------------------------- 2: wizard/initial_setup

    private void activate(Run run, String activationCode, PbxSpec spec) {
        if (StringUtils.isBlank(activationCode)) {
            throw new Stop("The Yeastar activation code is needed for this step and is not stored. Run setupVoicePbx again with it; the finished steps are skipped.");
        }
        if (StringUtils.isBlank(spec.adminEmail)) {
            throw new Stop("The PBX administrator's e-mail address is required by the Yeastar setup wizard");
        }
        if (run.dry) {
            run.step("initial-setup", "dryrun: would POST wizard/initial_setup (activation.code=***, administrator admin, timezone " + timezone() + ", reboot, no network block)");
            return;
        }
        String password = repo.adminPassword(run.pbx.uuid);
        boolean fresh = password == null;
        if (fresh) {
            password = AdminPassword.generate();
            repo.setAdminPassword(run.pbx.uuid, password);
        }
        run.step("initial-setup", "running");
        PseGateway.InitialSetup r;
        try {
            r = pse.initialSetup(run.pbx.baseUrl, run.pbx.tlsSha256, spec.adminEmail, password, activationCode, timezone());
        } catch (YeastarException e) {
            if (e.errcode() != 0) {
                if (fresh) {
                    repo.clearAdminPassword(run.pbx.uuid);
                }
                throw new Stop("The PSE refused initial_setup: " + e.getMessage() + (fresh ? "" : ". It may already have been set up by an earlier attempt: "
                        + "if so, enter its API Client ID and Secret with updateVoicePbx and run setup again"));
            }
            throw new Stop("initial_setup got no clear answer (" + e.getMessage() + "). The PSE may have been activated: the generated admin password is kept. "
                    + "Check the PSE, then run setupVoicePbx again");
        }
        repo.setApiCredentials(run.pbx.uuid, r.clientId, r.clientSecret);
        run.pbx.hasApiCredentials = true;
        run.pbx.hasAdminPassword = true;
        run.activatedNow = true;
        history.record("pbx", run.pbx.uuid, "VOICE.PBX.ACTIVATED", "PSE activated (" + StringUtils.defaultString(r.activationStatus) + ", "
                + StringUtils.defaultString(r.licenseType) + "); admin password generated and stored encrypted; API credentials stored", run.actor);
        run.step("initial-setup", "done: " + StringUtils.defaultString(r.activationStatus) + ", expires " + StringUtils.defaultString(r.expiration));
    }

    // ---------------------------------------------------------------- 3: API ready

    private void waitForApi(Run run) {
        run.step("api-ready", "waiting for the PBX API");
        String[] hp = YeastarPseGateway.hostPort(run.pbx.baseUrl);
        int port = Integer.parseInt(hp[1]);
        if (run.activatedNow) {
            pause(timing.rebootSettle);
        }
        if (!waitFor(timing.rebootWait, () -> pse.answers(hp[0], port, run.pbx.tlsSha256))) {
            throw new Stop("The PBX did not answer again after activation within " + timing.rebootWait / 60_000 + " minutes");
        }
        YeastarReads.SystemInfo info = null;
        YeastarReads.Capacity cap = null;
        YeastarException last = null;
        // at most two token requests: five failures would block this server's IP on the PBX
        for (int attempt = 1; attempt <= 2 && info == null; attempt++) {
            try {
                PseApi api = pse.api(run.pbx.id);
                info = api.systemInformation();
                cap = api.systemCapacity();
            } catch (YeastarException e) {
                last = e;
                if (e.errcode() == 70656 || e.errcode() == 70123) {
                    throw new Stop("The PBX API is not enabled (" + e.getMessage() + "). Complete in the PBX UI: Integrations > API > enable, add this server's IP, "
                            + "then run updateVoicePbx with the Client ID and Secret and run setupVoicePbx again to resume");
                }
                if (attempt < 2) {
                    pause(timing.apiRetryGap);
                }
            }
        }
        if (info == null) {
            throw new Stop("The PBX API did not answer after activation: " + (last == null ? "" : last.getMessage()));
        }
        if (compareVersions(info.firmware, MIN_FIRMWARE) < 0) {
            throw new Stop("Firmware " + info.firmware + " is older than " + MIN_FIRMWARE + ", the first version that can be set up through the API");
        }
        ObjectNode capJson = MAPPER.createObjectNode();
        capJson.put("extensions", cap.extensionCapacity);
        capJson.put("extensions_used", cap.extensionUsed);
        capJson.put("concurrent", cap.concurrentCapacity);
        repo.setVersion(run.pbx.uuid, info.firmware, capJson.toString());
        repo.setSetupState(run.pbx.uuid, PbxRow.COMPLETED);
        repo.setRunningSince(run.pbx.uuid, null);
        run.step("api-ready", "token and system information OK, firmware " + info.firmware + "; the setup-wizard watch is off for this PBX");
        history.record("pbx", run.pbx.uuid, "VOICE.PBX.SETUP.COMPLETED", "PSE setup completed, firmware " + info.firmware, run.actor);
    }

    static int compareVersions(String a, String b) {
        String[] x = StringUtils.defaultString(a).split("\\.");
        String[] y = StringUtils.defaultString(b).split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && x[i].matches("\\d+") ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && y[i].matches("\\d+") ? Integer.parseInt(y[i]) : 0;
            if (p != q) {
                return Integer.compare(p, q);
            }
        }
        return 0;
    }

    // ---------------------------------------------------------------- 4 to 9: configure

    private void checkNumbersOwned(Run run, PbxSpec spec) {
        for (String did : spec.dids) {
            OwnerRef o = numbers.findOwner(did, Instant.now());
            if (o == null || o.domainId != run.domainId) {
                throw new Stop("Number " + did + " is not assigned to this customer, so it cannot be routed to its PBX");
            }
        }
    }

    private <T> T write(Run run, String step, String description, Supplier<T> action) {
        if (run.dry) {
            run.step(step, "dryrun: would " + description);
            run.created++;
            return null;
        }
        T r = action.get();
        run.created++;
        run.step(step, "created: " + description);
        return r;
    }

    private void configure(Run run, PbxSpec spec) {
        PbxRow pbx = run.pbx;
        if (pbx.baseUrl == null) {
            throw new Stop("This PBX has no API address; set it with updateVoicePbx");
        }
        PseApi api = pse.api(pbx.id);
        List<YeastarReads.Trunk> pbxTrunks = api.trunks();
        List<YeastarReads.Extension> pbxExts = api.extensions();
        List<PseApi.Named> inbound = api.inboundRoutes();
        List<PseApi.Named> outbound = api.outboundRoutes();

        // trunk
        Long pbxTrunkId = null;
        TrunkRef ref = trunkRef(run, spec);
        if (ref != null) {
            String name = PseApi.pseName("NetSIP_" + ref.sipUser);
            YeastarReads.Trunk found = null;
            for (YeastarReads.Trunk t : pbxTrunks) {
                if (name.equals(t.name)) {
                    found = t;
                }
            }
            if (found != null) {
                if (!StringUtils.equals(found.username, ref.sipUser) || found.hostPort == null || !found.hostPort.startsWith(CARRIER_HOST)) {
                    throw new Stop("Conflict: the PBX already has a trunk named '" + name + "' with different values (user " + found.username + ", host "
                            + found.hostPort + "). It was not changed; rename or delete it in the PBX UI");
                }
                pbxTrunkId = found.id;
                run.existing++;
                run.step("trunk", "exists on the PBX: " + name);
            } else {
                final TrunkRef tref = ref;
                final String pw = trunkPassword(run, ref);
                pbxTrunkId = write(run, "trunk", "register trunk '" + name + "' to " + CARRIER_HOST + " (user " + ref.sipUser + ", password ***)",
                        () -> api.createRegisterTrunk(name, CARRIER_HOST, CARRIER_PORT, tref.sipUser, pw, tref.sipUser, CODECS));
                if (pbxTrunkId != null) {
                    waitForTrunk(run, api, pbxTrunkId);
                }
            }
        } else if (run.dry && spec.offeringId != null) {
            run.step("trunk", "dryrun: would register the new OTW trunk on the PBX once it exists");
        } else {
            run.step("trunk", "none requested");
        }
        boolean haveTrunk = pbxTrunkId != null || run.dry && (ref != null || spec.offeringId != null);

        // extensions
        Map<String, Long> extIds = new HashMap<>();
        for (YeastarReads.Extension e : pbxExts) {
            extIds.put(e.number, e.id);
        }
        for (PbxSpec.Ext e : spec.extensions) {
            if (extIds.containsKey(e.number)) {
                run.existing++;
                run.step("extension " + e.number, "exists on the PBX");
                continue;
            }
            String first = e.name.contains(" ") ? e.name.substring(0, e.name.indexOf(' ')) : e.name;
            String last = e.name.contains(" ") ? e.name.substring(e.name.indexOf(' ') + 1).trim() : null;
            // the PBX needs two passwords per extension; nobody is meant to know them (users reset theirs, phones are provisioned), so they are not kept
            Long id = write(run, "extension " + e.number, "extension " + e.number + " (" + e.name + ")",
                    () -> api.createExtension(e.number, first, last, e.email, AdminPassword.randomSecret(), AdminPassword.randomSecret()));
            if (id != null) {
                extIds.put(e.number, id);
            }
        }

        // routes
        if (!spec.dids.isEmpty() && pbxTrunkId == null && !run.dry) {
            throw new Stop("Numbers were given but there is no trunk to route them through");
        }
        if (!spec.dids.isEmpty()) {
            if (exists(inbound, INBOUND_ROUTE)) {
                run.existing++;
                run.step("inbound-route", "exists on the PBX: " + INBOUND_ROUTE);
            } else {
                final Long trunkIdForRoute = pbxTrunkId;
                final Long dflt = extIds.get(spec.defaultExtension);
                write(run, "inbound-route", "inbound route '" + INBOUND_ROUTE + "' for " + spec.dids.size() + " number(s) to extension " + spec.defaultExtension,
                        () -> api.createInboundRoute(INBOUND_ROUTE, trunkIdForRoute, spec.dids, dflt));
            }
        }
        if (haveTrunk) {
            if (exists(outbound, OUTBOUND_ROUTE)) {
                run.existing++;
                run.step("outbound-route", "exists on the PBX: " + OUTBOUND_ROUTE);
            } else if (extIds.isEmpty() && !run.dry) {
                run.step("outbound-route", "skipped: the PBX has no extensions to allow");
            } else {
                final Long trunkIdForRoute = pbxTrunkId;
                final List<Long> ids = new ArrayList<>(extIds.values());
                write(run, "outbound-route", "outbound route '" + OUTBOUND_ROUTE + "' (X.) via the trunk", () -> api.createOutboundRoute(OUTBOUND_ROUTE, trunkIdForRoute, ids));
            }
        }

        // carrier side: send the numbers to the trunk
        if (!spec.dids.isEmpty() && (ref != null || run.dry && spec.offeringId != null)) {
            routeNumbers(run, spec, ref);
        }
        if (pbx.trunkId == null && ref != null && !run.dry) {
            repo.setTrunk(pbx.uuid, ref.id);
        }
        repo.saveSpec(pbx.uuid, spec.toJson());
    }

    private static boolean exists(List<PseApi.Named> list, String name) {
        for (PseApi.Named n : list) {
            if (name.equals(n.name)) {
                return true;
            }
        }
        return false;
    }

    /** The OTW trunk the PBX uses: the one recorded, an existing one of the customer, or a new one from the offering. Null when none was asked for. */
    private TrunkRef trunkRef(Run run, PbxSpec spec) {
        if (run.pbx.trunkId != null) {
            TrunkRef t = repo.trunkRef(run.pbx.trunkId);
            if (t != null) {
                return t;
            }
        }
        if (spec.trunkSipUser != null) {
            TrunkRef t = trunks.find(spec.trunkSipUser);
            if (t == null) {
                throw new Stop("Trunk " + spec.trunkSipUser + " was not found");
            }
            if (t.domainId == null || t.domainId != run.domainId) {
                throw new Stop("Trunk " + spec.trunkSipUser + " does not belong to this customer");
            }
            return t;
        }
        if (spec.offeringId == null) {
            return null;
        }
        Long offering = repo.offeringId(spec.offeringId);
        if (offering == null) {
            throw new Stop("Offering " + spec.offeringId + " was not found");
        }
        if (run.dry) {
            run.step("otw-trunk", "dryrun: would create an OTW trunk from offering " + spec.offeringId + " for " + run.pbx.name + " (IP authentication from the PBX address)");
            run.created++;
            return null;
        }
        Long provider = providerId.get();
        if (provider == null) {
            throw new Stop("No Voice provider is enabled");
        }
        TrunkSpec ts = new TrunkSpec();
        ts.providerId = provider;
        ts.domainId = run.domainId;
        ts.offeringId = offering;
        ts.alias = run.pbx.name;
        String host = YeastarPseGateway.hostPort(run.pbx.baseUrl)[0];
        ts.ipAuth = new ArrayList<>(Arrays.asList(host + "/32"));
        ts.actorUserId = run.actor;
        run.step("otw-trunk", "creating a trunk from the offering");
        TrunkCreated created = trunks.create(ts);
        repo.setTrunk(run.pbx.uuid, created.trunk.id);
        run.pbx.trunkId = created.trunk.id;
        run.created++;
        run.step("otw-trunk", "created: " + created.trunk.sipUser + " (IP authentication " + host + "/32)");
        history.record("pbx", run.pbx.uuid, "VOICE.PBX.TRUNK", "OTW trunk " + created.trunk.sipUser + " created for this PBX", run.actor);
        run.newTrunkPassword = created.password();
        return created.trunk;
    }

    private String trunkPassword(Run run, TrunkRef ref) {
        if (run.dry) {
            return null;
        }
        String pw = run.newTrunkPassword;
        run.newTrunkPassword = null;
        if (pw != null) {
            return pw;
        }
        // an earlier run created the trunk, or it is an existing one: a live read from OTW (D14); the value is never stored
        history.record("pbx", run.pbx.uuid, "VOICE.PBX.TRUNK", "Password of trunk " + ref.sipUser + " read from OTW to configure this PBX", run.actor);
        return trunks.fetchPassword(ref);
    }

    private void waitForTrunk(Run run, PseApi api, long trunkId) {
        run.step("trunk-registration", "waiting for the trunk to register");
        final int[] status = {0};
        boolean settled = waitFor(timing.trunkWait, () -> {
            for (YeastarReads.Trunk t : api.trunks()) {
                if (t.id == trunkId) {
                    status[0] = t.status;
                    return t.status != 4 && t.status != 41 && t.status != 42 && t.status != 0;
                }
            }
            return false;
        });
        if (settled) {
            run.step("trunk-registration", "status " + status[0] + " (idle or busy is healthy)");
        } else {
            String w = "The trunk has not registered (status " + status[0] + "); check the SIP credentials and the PBX's public address at OTW";
            run.out.warnings.add(w);
            run.step("trunk-registration", "warning: " + w);
        }
    }

    private void routeNumbers(Run run, PbxSpec spec, TrunkRef ref) {
        if (run.dry) {
            run.step("route-numbers", "dryrun: would route " + spec.dids.size() + " number(s) at OTW to " + (ref == null ? "the new trunk" : "trunk " + ref.sipUser));
            run.created += spec.dids.size();
            return;
        }
        for (String did : spec.dids) {
            numbers.route(did, Collections.singletonList(new Destination(Destination.Type.TRUNK, ref.sipUser)), run.actor);
            run.created++;
        }
        run.step("route-numbers", "routed " + spec.dids.size() + " number(s) at OTW to trunk " + ref.sipUser);
        history.record("pbx", run.pbx.uuid, "VOICE.PBX.ROUTE", spec.dids.size() + " number(s) routed to trunk " + ref.sipUser, run.actor);
    }
}
