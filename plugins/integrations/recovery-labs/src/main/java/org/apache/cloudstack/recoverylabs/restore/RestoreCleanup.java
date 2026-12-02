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
package org.apache.cloudstack.recoverylabs.restore;

import java.util.Locale;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.core.vbr.VbrRestClient;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.utils.exception.CloudRuntimeException;

/**
 * The deletes of the restore lane, each reading its result back: a driver's teardown, the {@code ResourceReaper} for rows nobody remembers and the orphan
 * purge all go through here. "Already gone" is success. A VM is deleted only inside the target's VMID range and only when its name starts with
 * {@code rl-} ({@link PveOps#destroyLabVm}). Nothing here ever migrates an Instant Recovery VM.
 */
public class RestoreCleanup {
    private static final Logger LOG = LogManager.getLogger(RestoreCleanup.class);

    @Inject
    private TargetCatalog catalog;
    @Inject
    private SourceDirectory sources;
    @Inject
    private PveFactory pves;
    @Inject
    private VeeamFactory veeams;

    private Pause pause = Pause.REAL;
    private long pollMillis = 2000;
    private int tries = 15;

    public RestoreCleanup() {
    }

    public RestoreCleanup(TargetCatalog catalog, SourceDirectory sources, PveFactory pves, VeeamFactory veeams, Pause pause) {
        this.catalog = catalog;
        this.sources = sources;
        this.pves = pves;
        this.veeams = veeams;
        this.pause = pause;
        this.pollMillis = 0;
        this.tries = 3;
    }

    private TargetRef target(long id) {
        TargetRef t = catalog.find(id);
        if (t == null) {
            throw new CloudRuntimeException("Target " + id + " no longer exists, so its leftovers cannot be removed from here");
        }
        return t;
    }

    private SourceRef source(long id) {
        SourceRef s = sources.find(id);
        if (s == null) {
            throw new CloudRuntimeException("Source " + id + " no longer exists, so its sessions cannot be stopped from here");
        }
        return s;
    }

    /** @return true when the VM is verified gone */
    public boolean destroyVm(long targetId, int vmid) {
        TargetRef t = target(targetId);
        return PveOps.destroyLabVm(pves.open(t), vmid, PveLabDriver.min(t), PveLabDriver.max(t), pause, pollMillis, tries);
    }

    /** Waits (a bounded number of polls) for the plug-in to remove an Instant Recovery VM after its session was stopped. */
    public boolean waitVmGone(long targetId, int vmid) {
        PveRest pve = pves.open(target(targetId));
        for (int i = 0; i < tries; i++) {
            if (PveOps.find(PveOps.vms(pve), vmid) == null) {
                return true;
            }
            pause.sleep(pollMillis);
        }
        return false;
    }

    private static boolean notFound(RuntimeException e) {
        return e.getMessage() != null && (e.getMessage().contains("HTTP 404") || e.getMessage().toLowerCase(Locale.ROOT).contains("not found"));
    }

    private static boolean ended(VbrRestClient.Session s) {
        String state = s.state == null ? "" : s.state;
        return "Stopped".equalsIgnoreCase(state) || "Finished".equalsIgnoreCase(state) || "Failed".equalsIgnoreCase(s.result);
    }

    /** Stops publishing an Instant Recovery session. @return true when the session is verified ended or unknown to Veeam */
    public boolean stopIr(long sourceId, String sessionId) {
        VeeamApi api = veeams.open(source(sourceId));
        try {
            VbrRestClient.Session before = api.instantRecoverySession(sessionId);
            if (ended(before)) {
                return true;
            }
        } catch (RuntimeException e) {
            if (notFound(e)) {
                return true;
            }
            throw e;
        }
        try {
            api.stopInstantRecoverySession(sessionId);
        } catch (RuntimeException e) {
            if (!notFound(e)) {
                LOG.warn("Stopping Instant Recovery session {}: {}", sessionId, e.getMessage());
            }
        }
        for (int i = 0; i < tries; i++) {
            try {
                if (ended(api.instantRecoverySession(sessionId))) {
                    return true;
                }
            } catch (RuntimeException e) {
                if (notFound(e)) {
                    return true;
                }
                throw e;
            }
            pause.sleep(pollMillis);
        }
        return false;
    }

    /** Stops a plug-in restore session if it still runs. @return true when it is verified ended or unknown to Veeam */
    public boolean stopRestore(long sourceId, String sessionId) {
        VeeamApi api = veeams.open(source(sourceId));
        try {
            if (ended(api.restoreSession(sessionId))) {
                return true;
            }
        } catch (RuntimeException e) {
            if (notFound(e)) {
                return true;
            }
            throw e;
        }
        try {
            api.stopSession(sessionId);
        } catch (RuntimeException e) {
            if (!notFound(e)) {
                LOG.warn("Stopping restore session {}: {}", sessionId, e.getMessage());
            }
        }
        for (int i = 0; i < tries; i++) {
            try {
                if (ended(api.restoreSession(sessionId))) {
                    return true;
                }
            } catch (RuntimeException e) {
                if (notFound(e)) {
                    return true;
                }
                throw e;
            }
            pause.sleep(pollMillis);
        }
        return false;
    }

    /**
     * For a row written before the session id was known: stops the running plug-in sessions whose name or description holds the lab VM name. When Veeam lists
     * none, the session is gone (or never started). The plug-in's naming of an Instant Recovery session is not proven (DESIGN 15).
     */
    public boolean stopByName(long sourceId, String labName) {
        VeeamApi api = veeams.open(source(sourceId));
        boolean allEnded = true;
        for (VeeamApi.PluginSession s : api.sessions(200)) {
            String hay = (s.name == null ? "" : s.name) + " " + (s.description == null ? "" : s.description);
            if (!hay.contains(labName) || "Finished".equalsIgnoreCase(s.state) || "Stopped".equalsIgnoreCase(s.state)) {
                continue;
            }
            try {
                api.stopInstantRecoverySession(s.id);
            } catch (RuntimeException e) {
                if (!notFound(e)) {
                    api.stopSession(s.id);
                }
            }
            allEnded &= stopIr(sourceId, s.id) || stopRestore(sourceId, s.id);
        }
        return allEnded;
    }

    public boolean unpublish(long sourceId, String mountId) {
        VeeamApi api = veeams.open(source(sourceId));
        if (!api.publishExists(mountId)) {
            return true;
        }
        api.unpublish(mountId);
        for (int i = 0; i < tries; i++) {
            if (!api.publishExists(mountId)) {
                return true;
            }
            pause.sleep(pollMillis);
        }
        return false;
    }

    /** Deletes a disk image of the lab (a leftover of a full restore or of the 1c copy path). Only volumes named {@code rl-} or of a VMID in the lab range. */
    public boolean deleteVolume(long targetId, String node, String storage, String volume) {
        TargetRef t = target(targetId);
        PveRest pve = pves.open(t);
        PveOps.Volume found = null;
        for (PveOps.Volume v : PveOps.volumes(pve, node, storage)) {
            if (v.volid.equals(storage + ":" + volume) || v.name.equals(volume)) {
                found = v;
            }
        }
        if (found == null) {
            return true;
        }
        boolean labName = found.name.startsWith(PveOps.PREFIX);
        boolean labVmid = found.vmid != null && PveOps.inRange(found.vmid, PveLabDriver.min(t), PveLabDriver.max(t));
        if (!labName && !labVmid) {
            throw new CloudRuntimeException("Refusing to delete volume " + found.volid + ": its name does not start with " + PveOps.PREFIX
                    + " and it belongs to no VMID of the lab range");
        }
        pve.delete("/nodes/" + PveOps.enc(node) + "/storage/" + PveOps.enc(storage) + "/content/" + PveOps.enc(found.volid), null);
        for (int i = 0; i < tries; i++) {
            boolean still = false;
            for (PveOps.Volume v : PveOps.volumes(pve, node, storage)) {
                still |= v.volid.equals(found.volid);
            }
            if (!still) {
                return true;
            }
            pause.sleep(pollMillis);
        }
        return false;
    }
}
