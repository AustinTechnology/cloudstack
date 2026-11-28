// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import java.util.List;
import java.util.Map;

/** Typed API/engine boundary. DTOs intentionally contain no credential material. */
public interface HyperVMigrationService {
    enum StorageTier { STANDARD_SSD, PREMIUM_HDD, STANDARD_HDD }
    enum Phase { PLANNED, PREPARING, CUTOVER, BOOT_CHECK, IP_RESTORE, RESTART, FINALIZE, ROLLBACK, CLEANUP, COMPLETED, FAILED, ARCHIVED }

    final class Source {
        private final String id;
        private final String name;
        private final String clusterName;
        private final List<String> seedHosts;
        private final String transport;
        private final boolean tlsVerify;
        private final String credentialRef;
        private final boolean configured;

        public Source(String id, String name, String clusterName, List<String> seedHosts, String transport, boolean tlsVerify, String credentialRef, boolean configured) {
            this.id = id;
            this.name = name;
            this.clusterName = clusterName;
            this.seedHosts = seedHosts;
            this.transport = transport;
            this.tlsVerify = tlsVerify;
            this.credentialRef = credentialRef;
            this.configured = configured;
        }

        public String id() { return id; }

        public String name() { return name; }

        public String clusterName() { return clusterName; }

        public List<String> seedHosts() { return seedHosts; }

        public String transport() { return transport; }

        public boolean tlsVerify() { return tlsVerify; }

        public String credentialRef() { return credentialRef; }

        public boolean configured() { return configured; }
    }
    final class NodeAccess {
        private final String id;
        private final String name;
        private final String clusterUuid;
        private final String sshUser;
        private final String engineSha256;
        private final List<String> pinnedHostnames;
        private final String publicKey;
        private final String authorizedKeysLine;
        private final boolean tested;
        private final String readiness;

        public NodeAccess(String id, String name, String clusterUuid, String sshUser, String engineSha256, List<String> pinnedHostnames, String publicKey, String authorizedKeysLine, boolean tested, String readiness) {
            this.id = id;
            this.name = name;
            this.clusterUuid = clusterUuid;
            this.sshUser = sshUser;
            this.engineSha256 = engineSha256;
            this.pinnedHostnames = pinnedHostnames;
            this.publicKey = publicKey;
            this.authorizedKeysLine = authorizedKeysLine;
            this.tested = tested;
            this.readiness = readiness;
        }

        public String id() { return id; }

        public String name() { return name; }

        public String clusterUuid() { return clusterUuid; }

        public String sshUser() { return sshUser; }

        public String engineSha256() { return engineSha256; }

        public List<String> pinnedHostnames() { return pinnedHostnames; }

        public String publicKey() { return publicKey; }

        public String authorizedKeysLine() { return authorizedKeysLine; }

        public boolean tested() { return tested; }

        public String readiness() { return readiness; }
    }
    final class Candidate {
        private final String sourceGuid;
        private final String name;
        private final Integer cpu;
        private final Long memoryBytes;
        private final boolean inCloudStack;
        private final String cloudStackVmId;
        private final String owner;
        private final boolean eligible;
        private final List<String> blockers;
        private final List<String> warnings;
        private final List<Map<String, Object>> disks;
        private final List<Map<String, Object>> nics;

        public Candidate(String sourceGuid, String name, Integer cpu, Long memoryBytes, boolean inCloudStack, String cloudStackVmId, String owner, boolean eligible, List<String> blockers, List<String> warnings, List<Map<String, Object>> disks, List<Map<String, Object>> nics) {
            this.sourceGuid = sourceGuid;
            this.name = name;
            this.cpu = cpu;
            this.memoryBytes = memoryBytes;
            this.inCloudStack = inCloudStack;
            this.cloudStackVmId = cloudStackVmId;
            this.owner = owner;
            this.eligible = eligible;
            this.blockers = blockers;
            this.warnings = warnings;
            this.disks = disks;
            this.nics = nics;
        }

        public String sourceGuid() { return sourceGuid; }

        public String name() { return name; }

        public Integer cpu() { return cpu; }

        public Long memoryBytes() { return memoryBytes; }

        public boolean inCloudStack() { return inCloudStack; }

        public String cloudStackVmId() { return cloudStackVmId; }

        public String owner() { return owner; }

        public boolean eligible() { return eligible; }

        public List<String> blockers() { return blockers; }

        public List<String> warnings() { return warnings; }

        public List<Map<String, Object>> disks() { return disks; }

        public List<Map<String, Object>> nics() { return nics; }
    }
    final class Job {
        private final String id;
        private final String engineJobId;
        private final String sourceGuid;
        private final String sourceName;
        private final String phase;
        private final String phaseLabel;
        private final String pendingDecision;
        private final long revision;
        private final String targetNode;
        private final Integer targetVmid;
        private final boolean archived;
        private final Map<String, Object> planReview;

        public Job(String id, String engineJobId, String sourceGuid, String sourceName, String phase, String phaseLabel, String pendingDecision, long revision, String targetNode, Integer targetVmid, boolean archived, Map<String, Object> planReview) {
            this.id = id;
            this.engineJobId = engineJobId;
            this.sourceGuid = sourceGuid;
            this.sourceName = sourceName;
            this.phase = phase;
            this.phaseLabel = phaseLabel;
            this.pendingDecision = pendingDecision;
            this.revision = revision;
            this.targetNode = targetNode;
            this.targetVmid = targetVmid;
            this.archived = archived;
            this.planReview = planReview;
        }

        public String id() { return id; }

        public String engineJobId() { return engineJobId; }

        public String sourceGuid() { return sourceGuid; }

        public String sourceName() { return sourceName; }

        public String phase() { return phase; }

        public String phaseLabel() { return phaseLabel; }

        public String pendingDecision() { return pendingDecision; }

        public long revision() { return revision; }

        public String targetNode() { return targetNode; }

        public Integer targetVmid() { return targetVmid; }

        public boolean archived() { return archived; }

        public Map<String, Object> planReview() { return planReview; }
    }
    final class Decision {
        private final String name;
        private final String explanation;
        private final List<String> choices;
        private final String defaultChoice;
        private final boolean requiresConfirmation;
        private final List<Map<String, Object>> reviewData;

        public Decision(String name, String explanation, List<String> choices, String defaultChoice, boolean requiresConfirmation, List<Map<String, Object>> reviewData) {
            this.name = name;
            this.explanation = explanation;
            this.choices = choices;
            this.defaultChoice = defaultChoice;
            this.requiresConfirmation = requiresConfirmation;
            this.reviewData = reviewData;
        }

        public String name() { return name; }

        public String explanation() { return explanation; }

        public List<String> choices() { return choices; }

        public String defaultChoice() { return defaultChoice; }

        public boolean requiresConfirmation() { return requiresConfirmation; }

        public List<Map<String, Object>> reviewData() { return reviewData; }
    }
    final class Event {
        private final String id;
        private final String type;
        private final String description;
        private final String username;
        private final String created;

        public Event(String id, String type, String description, String username, String created) {
            this.id = id;
            this.type = type;
            this.description = description;
            this.username = username;
            this.created = created;
        }

        public String id() { return id; }

        public String type() { return type; }

        public String description() { return description; }

        public String username() { return username; }

        public String created() { return created; }
    }

    List<Source> listSources();
    List<NodeAccess> listNodeAccess();
    List<Candidate> listCandidates(String sourceId);
    Map<String, Object> targets(String nodeAccessId);
    Map<String, Object> testNode(String nodeAccessId);
    Map<String, Object> plan(Map<String, Object> answers, boolean dryRun);
    List<Job> listJobs(boolean includeArchived);
    Job getJob(String id);
    List<Event> listEvents(String jobId);
    Decision nextDecision(String jobId);
    Job decide(String jobId, String decision, String answer, Map<String, Object> payload, long expectedRevision);
    Job archive(String jobId);
    Job restore(String jobId);
}
