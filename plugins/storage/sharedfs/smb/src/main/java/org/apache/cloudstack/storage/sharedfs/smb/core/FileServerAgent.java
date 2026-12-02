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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import javax.inject.Inject;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * The job framework and the agent-channel client of core (DESIGN 7.2). Every piece of work in a guest is one {@code fileshare_job}: at most
 * one in flight per file server, bounded by {@code fileshares.job.timeout}, with its outcome (Running, Completed, Failed, TimedOut) recorded.
 * Lanes run their own work through {@link #run}; they never talk to the guest or to the channel themselves.
 */
public class FileServerAgent {
    private static final Logger LOG = LogManager.getLogger(FileServerAgent.class);

    /** The work of a job. The result is stored (redacted) on the job row. */
    public interface JobBody {
        String run(JobStore.Job job) throws GuestAgentChannel.GuestAgentException;
    }

    @Inject
    private JobStore jobs;
    @Inject
    private FileServerStore servers;
    @Autowired(required = false)
    private List<GuestAgentChannel> channels = new ArrayList<>();
    @Autowired(required = false)
    private List<FileServerFlavor> flavors = new ArrayList<>();
    @Autowired(required = false)
    private List<DesiredStateContributor> contributors = new ArrayList<>();

    private final Map<Long, ReentrantLock> locks = new ConcurrentHashMap<>();

    // ---- what is available (checked before anything is created)

    public boolean channelAvailable() {
        return !channels.isEmpty();
    }

    public FileServerFlavor flavor(String name) {
        for (FileServerFlavor f : flavors) {
            if (f.name().equals(name)) {
                return f;
            }
        }
        return null;
    }

    public List<String> flavorNames() {
        List<String> names = new ArrayList<>();
        for (FileServerFlavor f : flavors) {
            names.add(f.name());
        }
        return names;
    }

    private GuestAgentChannel channel() {
        if (channels.isEmpty()) {
            throw new CloudRuntimeException("The guest agent channel is not available on this management server");
        }
        return channels.get(0);
    }

    // ---- jobs

    /** Runs a job on a file server: serialised per server, recorded, secret wiped at the end. Returns the job's result. */
    public String run(long serverId, String kind, String requestJson, Long userId, String secret, JobBody body) {
        ReentrantLock lock = locks.computeIfAbsent(serverId, k -> new ReentrantLock());
        try {
            if (!lock.tryLock(FileSharesConfig.JobTimeout.value(), TimeUnit.SECONDS)) {
                throw new CloudRuntimeException("Another job is still running on this file server");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CloudRuntimeException("Interrupted while waiting for the file server");
        }
        try {
            JobStore.Job job = jobs.start(serverId, kind, requestJson, userId, secret);
            try {
                String result = body.run(job);
                jobs.finish(job.id, JobStore.COMPLETED, result);
                return result;
            } catch (GuestAgentChannel.GuestAgentTimeoutException e) {
                jobs.finish(job.id, JobStore.TIMED_OUT, e.getMessage());
                throw new CloudRuntimeException("File server job " + kind + " timed out: " + e.getMessage());
            } catch (GuestAgentChannel.GuestAgentException | RuntimeException e) {
                jobs.finish(job.id, JobStore.FAILED, e.getMessage());
                throw new CloudRuntimeException("File server job " + kind + " failed: " + e.getMessage(), e);
            }
        } finally {
            lock.unlock();
        }
    }

    // ---- guest work

    /** Waits until the guest agent of the VM answers, polling every five seconds, for at most {@code fileshares.job.timeout}. */
    public void waitForGuestAgent(long vmId) throws GuestAgentChannel.GuestAgentException {
        long deadline = System.currentTimeMillis() + FileSharesConfig.JobTimeout.value() * 1000L;
        while (!channel().ping(vmId)) {
            if (System.currentTimeMillis() > deadline) {
                throw new GuestAgentChannel.GuestAgentTimeoutException("The guest agent did not answer in time");
            }
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GuestAgentChannel.GuestAgentException("Interrupted while waiting for the guest agent");
            }
        }
    }

    /**
     * One ping, no waiting: for background work (the snapshot scheduler) that must not hold its thread for {@code fileshares.job.timeout} on
     * a gateway whose guest agent does not answer.
     */
    public void requireGuestAgent(long vmId) throws GuestAgentChannel.GuestAgentException {
        if (!channel().ping(vmId)) {
            throw new GuestAgentChannel.GuestAgentException("The guest agent is not answering");
        }
    }

    /** Writes the payload's files, then runs its command; returns stdout. A non-zero exit code is a failure. */
    public String execute(long vmId, AgentPayload payload) throws GuestAgentChannel.GuestAgentException {
        for (AgentPayload.FileWrite w : payload.writes) {
            channel().writeFile(vmId, w.path, w.content, w.mode);
        }
        if (payload.argv.isEmpty()) {
            return "";
        }
        GuestAgentChannel.ExecResult r = channel().exec(vmId, payload.argv, null, payload.timeoutSeconds);
        if (r.exitCode != 0) {
            throw new GuestAgentChannel.GuestAgentException("The command exited with " + r.exitCode + ": " + StringUtils.abbreviate(Redact.text(r.stderr), 500));
        }
        return r.stdout == null ? "" : r.stdout;
    }

    /**
     * Writes a transient secret to a tmpfs file, runs the command that reads it and deletes it again, whatever the outcome (DESIGN 6.2).
     * The command is run by the flavour's payload; the secret is passed to the channel as a file write, never as an argument.
     */
    public String executeWithSecretFile(long vmId, AgentPayload payload, String secretPath, String secret) throws GuestAgentChannel.GuestAgentException {
        channel().writeFile(vmId, secretPath, secret.getBytes(StandardCharsets.UTF_8), "0600");
        try {
            return execute(vmId, payload);
        } finally {
            try {
                channel().exec(vmId, List.of("rm", "-f", secretPath), null, 30);
            } catch (GuestAgentChannel.GuestAgentException e) {
                // the agent also deletes the file; a failure here must not hide the real outcome
                LOG.warn("Could not delete the transient secret file on VM {}", vmId);
            }
        }
    }

    /** The full desired state of a server: core's sections plus every contributor's. Contains no secret. */
    public DesiredState desiredState(FileServer s) {
        DesiredState d = new DesiredState(s);
        d.section("identity", Map.of("hostname", s.hostname, "fqdn", StringUtils.defaultString(s.fqdn)));
        LinkedHashMap<String, Object> net = new LinkedHashMap<>();
        net.put("mode", s.ipMode);
        if (s.isStatic()) {
            net.put("address", s.staticIp);
            net.put("netmask", s.netmask);
            net.put("gateway", s.gateway);
        }
        net.put("dns", FileSharesConfig.parseList(s.dnsServers));
        d.section("network", net);
        d.section("firewall", Map.of("smbFrom", FileSharesConfig.parseList(s.allowedCidrs)));
        d.section("directory", Map.of("realm", StringUtils.defaultString(s.realm), "ou", StringUtils.defaultString(s.ou)));
        for (DesiredStateContributor c : contributors) {
            c.contribute(s, d);
        }
        return d;
    }

    /** First-boot: waits for the guest agent, installs the agent, applies the desired state, records the status. Run inside a job. */
    public String bootstrap(FileServer s, long vmId) throws GuestAgentChannel.GuestAgentException {
        FileServerFlavor f = requireFlavor(s);
        waitForGuestAgent(vmId);
        execute(vmId, f.bootstrap(s));
        return converge(s, vmId, f);
    }

    /** Sends the full desired state to the guest and reads the status back. Run inside a job. */
    public String converge(FileServer s, long vmId, FileServerFlavor f) throws GuestAgentChannel.GuestAgentException {
        execute(vmId, f.render(desiredState(s)));
        return refreshStatus(s, vmId, f);
    }

    /** Reads the status and stores it on the row. Returns the status JSON. */
    public String refreshStatus(FileServer s, long vmId, FileServerFlavor f) throws GuestAgentChannel.GuestAgentException {
        String json = execute(vmId, f.status(s));
        AgentStatus st = f.parseStatus(json);
        servers.updateStatus(s.id, st.health, st.agentVersion, st.capacityBytes, st.usedBytes, st.directoryState, json);
        return json;
    }

    public FileServerFlavor requireFlavor(FileServer s) {
        FileServerFlavor f = flavor(s.flavor);
        if (f == null) {
            throw new CloudRuntimeException("The file server flavour " + s.flavor + " is not available on this management server");
        }
        return f;
    }
}
