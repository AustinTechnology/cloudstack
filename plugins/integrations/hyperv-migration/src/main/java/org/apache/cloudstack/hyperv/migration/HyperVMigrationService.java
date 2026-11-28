package org.apache.cloudstack.hyperv.migration;

import java.util.List;
import java.util.Map;

/** Typed API/engine boundary. DTOs intentionally contain no credential material. */
public interface HyperVMigrationService {
    enum StorageTier { STANDARD_SSD, PREMIUM_HDD, STANDARD_HDD }
    enum Phase { PLANNED, PREPARING, CUTOVER, BOOT_CHECK, IP_RESTORE, RESTART, FINALIZE, ROLLBACK, CLEANUP, COMPLETED, FAILED, ARCHIVED }

    record Source(String id, String name, String clusterName, List<String> seedHosts,
                  String transport, boolean tlsVerify, String credentialRef, boolean configured) { }
    record NodeAccess(String id, String name, String clusterUuid, String sshUser,
                      String engineSha256, List<String> pinnedHostnames, String publicKey,
                      String authorizedKeysLine, boolean tested, String readiness) { }
    record Candidate(String sourceGuid, String name, Integer cpu, Long memoryBytes,
                     boolean inCloudStack, String cloudStackVmId, String owner,
                     boolean eligible, List<String> blockers, List<String> warnings,
                     List<Map<String, Object>> disks, List<Map<String, Object>> nics) { }
    record Job(String id, String engineJobId, String sourceGuid, String sourceName,
               String phase, String phaseLabel, String pendingDecision, long revision,
               String targetNode, Integer targetVmid, boolean archived,
               Map<String, Object> planReview) { }
    record Decision(String name, String explanation, List<String> choices, String defaultChoice,
                    boolean requiresConfirmation, List<Map<String, Object>> reviewData) { }
    record Event(String id, String type, String description, String username, String created) { }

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
