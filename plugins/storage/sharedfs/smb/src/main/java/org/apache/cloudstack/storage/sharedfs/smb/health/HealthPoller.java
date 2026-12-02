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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.apache.cloudstack.storage.sharedfs.smb.core.AgentStatus;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServer;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerAgent;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerStore;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAlerts;
import org.apache.cloudstack.storage.sharedfs.smb.core.FileSharesAlerts.State;
import org.apache.cloudstack.storage.sharedfs.smb.core.GuestAgentChannel;
import org.apache.cloudstack.storage.sharedfs.smb.core.Redact;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * One pass over the live file servers (DESIGN 9.4): reads the status of each running gateway through {@link FileServerAgent#refreshStatus},
 * counts consecutive failures, and raises alert 127 on transitions only. {@link FileSharesAlerts#raiseOnTransition} records the first state it
 * sees for a key without alerting, so nothing is raised for the first evaluation after a restart, and says "Recovered" on the way back.
 */
public class HealthPoller {
    private static final Logger LOG = LogManager.getLogger(HealthPoller.class);

    @Inject
    private HealthStore store;
    @Inject
    private FileServerStore servers;
    @Inject
    private FileServerAgent agent;
    @Inject
    private FileSharesAlerts alerts;
    @Autowired(required = false)
    private List<HealthContributor> contributors = new ArrayList<>();

    private final Map<Long, Integer> failures = new ConcurrentHashMap<>();

    /** Seams for tests. */
    int downFailures() {
        Integer n = FileSharesHealthConfig.DownFailures.value();
        return n == null || n < 1 ? 1 : n;
    }

    int capacityPercent() {
        Integer n = FileSharesHealthConfig.CapacityAlertPercent.value();
        return n == null ? 0 : n;
    }

    public List<HealthContributor> contributors() {
        return contributors;
    }

    public void pollOnce() {
        for (HealthTarget t : store.liveServers()) {
            try {
                poll(t);
            } catch (RuntimeException e) {
                LOG.warn("File Shares health poll of {} failed unexpectedly: {}", t.uuid, e.getMessage());
            }
            for (HealthContributor c : contributors) {
                try {
                    for (HealthContributor.Condition cond : c.conditions(t)) {
                        alerts.raiseOnTransition(cond.key, cond.state, cond.subject, cond.body);
                    }
                } catch (RuntimeException e) {
                    LOG.warn("A File Shares health contributor failed for {}: {}", t.uuid, e.getMessage());
                }
            }
        }
    }

    void poll(HealthTarget t) {
        if (!t.polled()) {
            // stopped, starting or being removed: not a fault, and the next poll starts counting afresh
            failures.remove(t.id);
            return;
        }
        if (!agent.channelAvailable()) {
            return;
        }
        FileServer s = servers.findById(t.id);
        FileServerFlavor f = s == null ? null : agent.flavor(s.flavor);
        if (f == null) {
            LOG.warn("File server {} cannot be polled: the flavour {} is not available", t.uuid, s == null ? "?" : s.flavor);
            return;
        }
        String label = "File server " + t.name + " (" + t.domainName + ")";
        String detail = "Server " + t.uuid + ", host name " + t.hostname + ", gateway VM " + t.vmId + ".";
        String error = null;
        AgentStatus status = null;
        try {
            status = f.parseStatus(agent.refreshStatus(s, t.vmId, f));
        } catch (GuestAgentChannel.GuestAgentException | RuntimeException e) {
            error = Redact.text(String.valueOf(e.getMessage()));
        }
        if (status != null) {
            failures.remove(t.id);
            boolean down = "down".equals(status.health);
            alerts.raiseOnTransition("down:" + t.uuid, down ? State.PROBLEM : State.OK, label + " is down",
                    detail + " The agent reports health 'down'.");
            if (status.directoryState != null) {
                boolean bad = "unreachable".equals(status.directoryState);
                alerts.raiseOnTransition("directory:" + t.uuid, bad ? State.PROBLEM : State.OK, label + " cannot reach its directory",
                        detail + " The directory state is 'unreachable'.");
            }
            int percent = capacityPercent();
            if (percent > 0 && status.capacityBytes != null && status.capacityBytes > 0 && status.usedBytes != null) {
                boolean full = status.usedBytes * 100 >= status.capacityBytes * percent;
                alerts.raiseOnTransition("capacity:" + t.uuid, full ? State.PROBLEM : State.OK, label + " is " + percent + "% full or more",
                        detail + " Used " + status.usedBytes + " of " + status.capacityBytes + " bytes.");
            }
            return;
        }
        int n = failures.merge(t.id, 1, Integer::sum);
        boolean down = n >= downFailures();
        if (down && !"down".equals(t.health)) {
            store.markDown(t.id);
        }
        LOG.debug("File server {} status poll failed ({} in a row): {}", t.uuid, n, error);
        alerts.raiseOnTransition("down:" + t.uuid, down ? State.PROBLEM : State.OK, label + " is down",
                detail + " The agent did not answer " + n + " times in a row: " + error);
    }
}
