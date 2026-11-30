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
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.voice.spi.Area;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.JobService;
import org.apache.cloudstack.voice.spi.JobState;
import org.apache.cloudstack.voice.spi.Mode;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.cloudstack.voice.spi.WriteGuard;
import org.apache.cloudstack.voice.yeastar.YeastarException;
import org.apache.cloudstack.voice.yeastar.YeastarReads;

/** In-memory stand-ins for the PBX lane's collaborators. Nothing here talks to a database, a PBX or CloudStack. */
final class PbxFakes {
    private PbxFakes() {
    }

    /** A clock that only moves when the flow sleeps. */
    static final class Clock {
        long now = 1_000_000L;

        long millis() {
            return now;
        }

        void sleep(long ms) {
            now += ms;
        }

        Instant instant() {
            return Instant.ofEpochMilli(now);
        }
    }

    static final class Repo implements PbxRepo {
        final Map<String, PbxRow> rows = new LinkedHashMap<>();
        final Map<String, String> adminPasswords = new HashMap<>();
        final Map<String, String[]> credentials = new HashMap<>();
        final Map<String, String> specs = new HashMap<>();
        final Map<Long, TrunkRef> trunkRefs = new HashMap<>();
        final List<ExtRow> cache = new ArrayList<>();
        int[] phones = new int[2];
        long nextId = 1;

        PbxRow add(String name, String vm, String state) {
            PbxRow r = new PbxRow();
            r.id = nextId++;
            r.uuid = "pbx-" + r.id;
            r.kind = "yeastar_pse";
            r.name = name;
            r.vmUuid = vm;
            r.setupState = state;
            r.health = "unknown";
            rows.put(r.uuid, r);
            return r;
        }

        @Override
        public PbxRow find(String uuid) {
            return rows.get(uuid);
        }

        @Override
        public PbxRow findById(long id) {
            for (PbxRow r : rows.values()) {
                if (r.id == id) {
                    return r;
                }
            }
            return null;
        }

        @Override
        public PbxRow insertPending(String uuid, String name, String vmUuid) {
            return add(name, vmUuid, PbxRow.PENDING);
        }

        @Override
        public List<PbxRow> all() {
            return new ArrayList<>(rows.values());
        }

        @Override
        public List<PbxRow> setupCandidates() {
            List<PbxRow> out = new ArrayList<>();
            for (PbxRow r : rows.values()) {
                if ("yeastar_pse".equals(r.kind) && r.vmUuid != null && r.inSetup()) {
                    out.add(r);
                }
            }
            return out;
        }

        @Override
        public void setSetupState(String uuid, String state) {
            rows.get(uuid).setupState = state;
        }

        @Override
        public void setEndpoint(String uuid, String baseUrl, String tlsSha256) {
            rows.get(uuid).baseUrl = baseUrl;
            rows.get(uuid).tlsSha256 = tlsSha256;
        }

        @Override
        public void setAdminPassword(String uuid, String plaintext) {
            adminPasswords.put(uuid, plaintext);
            rows.get(uuid).hasAdminPassword = true;
        }

        @Override
        public void clearAdminPassword(String uuid) {
            adminPasswords.remove(uuid);
            rows.get(uuid).hasAdminPassword = false;
        }

        @Override
        public String adminPassword(String uuid) {
            return adminPasswords.get(uuid);
        }

        @Override
        public void setApiCredentials(String uuid, String clientId, String clientSecret) {
            credentials.put(uuid, new String[] {clientId, clientSecret});
            rows.get(uuid).hasApiCredentials = true;
        }

        @Override
        public void setTrunk(String uuid, long trunkId) {
            rows.get(uuid).trunkId = trunkId;
        }

        @Override
        public void setVersion(String uuid, String version, String capacityJson) {
            rows.get(uuid).version = version;
            rows.get(uuid).capacityJson = capacityJson;
        }

        @Override
        public void setHealth(String uuid, String health, Instant lastSync) {
            rows.get(uuid).health = health;
            if (lastSync != null) {
                rows.get(uuid).lastSync = lastSync;
            }
        }

        @Override
        public void setRunningSince(String uuid, Instant since) {
            rows.get(uuid).runningSince = since;
        }

        @Override
        public void setWatchdogStopped(String uuid, Instant at) {
            rows.get(uuid).watchdogStopped = at;
        }

        @Override
        public String loadSpec(String uuid) {
            return specs.get(uuid);
        }

        @Override
        public void saveSpec(String uuid, String specJson) {
            specs.put(uuid, specJson);
        }

        @Override
        public void replaceExtensions(long pbxId, List<ExtRow> current, Instant seen) {
            cache.clear();
            cache.addAll(current);
        }

        @Override
        public List<ExtRow> extensions(long pbxId) {
            return cache;
        }

        @Override
        public int[] extensionCount(long pbxId) {
            return new int[] {cache.size(), 0};
        }

        @Override
        public int[] phoneCounts(long pbxId) {
            return phones;
        }

        @Override
        public TrunkRef trunkRef(long trunkId) {
            return trunkRefs.get(trunkId);
        }

        @Override
        public Long offeringId(String uuid) {
            return "offering-1".equals(uuid) ? Long.valueOf(7) : null;
        }
    }

    static final class Jobs implements JobService {
        final List<String> steps = new ArrayList<>();
        JobState state;
        String result;
        String error;

        @Override
        public String start(String resourceType, String resourceUuid, String kind, Mode mode, String requestRedacted, Long userId) {
            return "job-1";
        }

        @Override
        public void step(String jobUuid, String step, String state) {
            steps.add(step + ": " + state);
        }

        @Override
        public void vendorRef(String jobUuid, String vendorRef) {
        }

        @Override
        public void finish(String jobUuid, JobState s, String res, String err) {
            this.state = s;
            this.result = res;
            this.error = err;
        }

        String all() {
            return String.join("\n", steps) + "\n" + result + "\n" + error;
        }
    }

    static final class History implements HistoryService {
        final List<String> rows = new ArrayList<>();

        @Override
        public void record(String resourceType, String resourceUuid, String eventType, String description, Long userId) {
            rows.add(resourceType + "/" + eventType + ": " + description);
        }

        String all() {
            return String.join("\n", rows);
        }
    }

    static final class Guard implements WriteGuard {
        Mode mode = Mode.LIVE;
        final List<String> keys = new ArrayList<>();

        @Override
        public Verdict check(Area area, Collection<String> targetKeys) {
            keys.addAll(targetKeys);
            if (mode == Mode.OFF) {
                throw new IllegalStateException("voice.pbx.mode is off");
            }
            return mode == Mode.LIVE ? Verdict.SEND : Verdict.RECORD_ONLY;
        }

        @Override
        public Mode mode(Area area) {
            return mode;
        }
    }

    static final class Alerts implements VoiceAlerts {
        final List<String> raised = new ArrayList<>();
        final List<String> transitions = new ArrayList<>();

        @Override
        public void raiseOnTransition(String key, State newState, String subject, String body) {
            transitions.add(key + " " + newState + " " + subject);
        }

        @Override
        public void raise(String subject, String body) {
            raised.add(subject);
        }
    }

    /** A PSE: the tokenless wizard, the port, and the objects the configure steps create. */
    static final class Pse implements PseGateway, PseApi {
        boolean portUp = true;
        boolean initialised;
        int initialSetupCalls;
        String lastTimezone;
        int tokenAttempts;
        YeastarException initialSetupFailure;
        YeastarException apiFailure;
        YeastarException readFailure;
        String firmware = "83.25.0.27";
        String lastAdminPassword;
        String lastActivationCode;
        final List<String> trunkNames = new ArrayList<>();
        final List<YeastarReads.Trunk> trunks = new ArrayList<>();
        final List<YeastarReads.Extension> extensions = new ArrayList<>();
        final List<Named> inbound = new ArrayList<>();
        final List<Named> outbound = new ArrayList<>();
        final List<String> writes = new ArrayList<>();
        final Set<Long> settled = new java.util.HashSet<>();
        int trunkStatus = 1;
        long nextId = 100;
        String lastTrunkPassword;

        @Override
        public String fingerprint(String host, int port) throws java.io.IOException {
            if (!portUp) {
                throw new java.io.IOException("refused");
            }
            return "ab12cd34ef56ab12cd34ef56ab12cd34ef56ab12cd34ef56ab12cd34ef56ab12";
        }

        @Override
        public boolean answers(String host, int port, String tlsSha256) {
            return portUp;
        }

        @Override
        public InitialSetup initialSetup(String baseUrl, String tlsSha256, String adminEmail, String adminPassword, String activationCode, String timezone) {
            initialSetupCalls++;
            lastAdminPassword = adminPassword;
            lastActivationCode = activationCode;
            lastTimezone = timezone;
            if (initialSetupFailure != null) {
                throw initialSetupFailure;
            }
            initialised = true;
            InitialSetup r = new InitialSetup();
            r.clientId = "client-id";
            r.clientSecret = "client-secret";
            r.activationStatus = "trial";
            r.expiration = "12/23/2026";
            r.licenseType = "ep";
            return r;
        }

        @Override
        public PseApi api(long pbxId) {
            return this;
        }

        private void token() {
            tokenAttempts++;
            if (apiFailure != null) {
                throw apiFailure;
            }
        }

        @Override
        public YeastarReads.SystemInfo systemInformation() {
            token();
            YeastarReads.SystemInfo i = new YeastarReads.SystemInfo();
            i.firmware = firmware;
            return i;
        }

        @Override
        public YeastarReads.Capacity systemCapacity() {
            YeastarReads.Capacity c = new YeastarReads.Capacity();
            c.extensionCapacity = 800;
            return c;
        }

        @Override
        public List<YeastarReads.Extension> extensions() {
            if (readFailure != null) {
                throw readFailure;
            }
            return extensions;
        }

        @Override
        public List<YeastarReads.Trunk> trunks() {
            for (YeastarReads.Trunk t : trunks) {
                t.status = trunkStatus;
            }
            return trunks;
        }

        @Override
        public List<Named> inboundRoutes() {
            return inbound;
        }

        @Override
        public List<Named> outboundRoutes() {
            return outbound;
        }

        @Override
        public long createRegisterTrunk(String name, String host, int port, String username, String password, String authName, String codecs) {
            YeastarReads.Trunk t = new YeastarReads.Trunk();
            t.id = nextId++;
            t.name = name;
            t.username = username;
            t.hostPort = host + ":" + port;
            t.type = "register";
            trunks.add(t);
            lastTrunkPassword = password;
            writes.add("trunk " + name);
            return t.id;
        }

        @Override
        public long createExtension(String number, String firstName, String lastName, String email, String userPassword, String regPassword) {
            YeastarReads.Extension e = new YeastarReads.Extension();
            e.id = nextId++;
            e.number = number;
            e.name = firstName;
            extensions.add(e);
            writes.add("extension " + number);
            return e.id;
        }

        @Override
        public long createInboundRoute(String name, long trunkId, List<String> didPatterns, long defaultExtensionId) {
            inbound.add(new Named(nextId++, name));
            writes.add("inbound " + name + " " + didPatterns + " ext=" + defaultExtensionId);
            return nextId;
        }

        @Override
        public long createOutboundRoute(String name, long trunkId, List<Long> extensionIds) {
            outbound.add(new Named(nextId++, name));
            writes.add("outbound " + name + " " + extensionIds.size());
            return nextId;
        }
    }

    static final class Vms implements VmGateway {
        final Map<String, Vm> vms = new HashMap<>();
        final List<Vm> untracked = new ArrayList<>();
        final List<String> stopped = new ArrayList<>();
        RuntimeException stopFailure;

        Vm vm(String uuid, String state, String ip) {
            Vm v = new Vm();
            v.uuid = uuid;
            v.name = uuid;
            v.state = state;
            v.ipAddress = ip;
            vms.put(uuid, v);
            return v;
        }

        @Override
        public Vm find(String vmUuid) {
            return vms.get(vmUuid);
        }

        @Override
        public List<Vm> untrackedPseVms(Instant since, Set<String> trackedVmUuids) {
            List<Vm> out = new ArrayList<>();
            for (Vm v : untracked) {
                if (v.running() && !trackedVmUuids.contains(v.uuid) && since != null && !v.created.isBefore(since)) {
                    out.add(v);
                }
            }
            return out;
        }

        @Override
        public void stop(String vmUuid) {
            if (stopFailure != null) {
                throw stopFailure;
            }
            stopped.add(vmUuid);
            Vm v = vms.get(vmUuid);
            if (v != null) {
                v.state = "Stopped";
            }
            for (Vm u : untracked) {
                if (u.uuid.equals(vmUuid)) {
                    u.state = "Stopped";
                }
            }
        }
    }
}
