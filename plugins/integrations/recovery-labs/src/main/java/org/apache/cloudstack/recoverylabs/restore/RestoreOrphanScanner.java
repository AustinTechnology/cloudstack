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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.OrphanScanner;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.OrphanRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetCatalog;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Looks at every target and source for what no live run owns (DESIGN 4.6): PVE VMs that carry any lab marker (pool, the VMID range, the tag, the {@code rl-}
 * name), Veeam sessions named {@code rl-<run>-...}, and disk images with the prefix or of a lab VMID with no VM. {@code allMarkers} is true only for a VM that
 * carries all four markers, so only such a VM can be deleted by the sweeper; everything else is alert-only. A template (the verifier) is never an orphan.
 * Read-only: a scan never changes anything.
 */
public class RestoreOrphanScanner implements OrphanScanner {
    private static final Logger LOG = LogManager.getLogger(RestoreOrphanScanner.class);
    private static final Pattern LAB_SESSION = Pattern.compile("(^|[^A-Za-z0-9])rl-\\d+-");

    @Inject
    private TargetCatalog catalog;
    @Inject
    private SourceDirectory sources;
    @Inject
    private PveFactory pves;
    @Inject
    private VeeamFactory veeams;
    @Inject
    private RestoreReaper reaper;

    public RestoreOrphanScanner() {
    }

    public RestoreOrphanScanner(TargetCatalog catalog, SourceDirectory sources, PveFactory pves, VeeamFactory veeams, RestoreReaper reaper) {
        this.catalog = catalog;
        this.sources = sources;
        this.pves = pves;
        this.veeams = veeams;
        this.reaper = reaper;
    }

    @Override
    public List<OrphanRef> scan(Set<String> owned) {
        List<OrphanRef> out = new ArrayList<>();
        for (TargetRef t : catalog.list()) {
            if (t.kind != TargetKind.PROXMOX || t.config.get(TargetConfig.PVE_API) == null) {
                continue;
            }
            try {
                scanTarget(t, owned, out);
            } catch (RuntimeException e) {
                LOG.warn("Orphan scan of target {} failed: {}", t.name, e.getMessage());
            }
        }
        for (SourceRef s : sources.all()) {
            if (s.kind != SourceKind.VBR && s.kind != SourceKind.CC_RECOVERY) {
                continue;
            }
            try {
                scanSource(s, owned, out);
            } catch (RuntimeException e) {
                LOG.warn("Orphan scan of source {} failed: {}", s.name, e.getMessage());
            }
        }
        return out;
    }

    /**
     * True when a run's {@code verifier_vm} row ({@code <target id>/<node>/<vmid>}, the sandbox lane's form) names this VM. The verifier carries every lab
     * marker, so without this the live verifier of a running run was listed (and alerted) as an orphan (found in L1).
     */
    static boolean ownedAsVerifier(Set<String> owned, long targetId, int vmid) {
        String head = targetId + "/";
        String tail = "/" + vmid;
        for (String r : owned) {
            if (r != null && r.startsWith(head) && r.endsWith(tail) && r.split("/").length == 3) {
                return true;
            }
        }
        return false;
    }

    private void scanTarget(TargetRef t, Set<String> owned, List<OrphanRef> out) {
        PveRest pve = pves.open(t);
        int min = PveLabDriver.min(t);
        int max = PveLabDriver.max(t);
        String pool = t.config.get(TargetConfig.POOL);
        String tag = t.config.get(TargetConfig.TAG);
        List<PveOps.Vm> vms = PveOps.vms(pve);
        Set<Integer> present = new HashSet<>();
        for (PveOps.Vm vm : vms) {
            present.add(vm.vmid);
            if (vm.template) {
                continue;
            }
            boolean mPool = pool != null && pool.equals(vm.pool);
            boolean mRange = PveOps.inRange(vm.vmid, min, max);
            boolean mTag = tag != null && vm.tags.contains(tag);
            boolean mName = PveOps.prefixed(vm.name);
            if (!(mPool || mRange || mTag || mName)) {
                continue;
            }
            String ext = ExtRef.pve(t.id, vm.vmid);
            if (owned.contains(ext) || ownedAsVerifier(owned, t.id, vm.vmid)) {
                continue;
            }
            OrphanRef o = new OrphanRef();
            o.id = ext;
            o.kind = "pve_vm";
            o.extRef = ext;
            o.target = t.name;
            o.allMarkers = mPool && mRange && mTag && mName;
            List<String> missing = new ArrayList<>();
            if (!mPool) {
                missing.add("pool");
            }
            if (!mRange) {
                missing.add("VMID range");
            }
            if (!mTag) {
                missing.add("tag");
            }
            if (!mName) {
                missing.add("name prefix");
            }
            o.reason = "VM " + vm.vmid + " (" + vm.name + ") on " + vm.node + " (" + vm.status + ") belongs to no live run"
                    + (o.allMarkers ? "" : "; it lacks the " + String.join(", ", missing) + " marker, so it is alert-only");
            try {
                o.age = PveOps.createdOf(PveOps.config(pve, vm.node, vm.vmid));
            } catch (RuntimeException e) {
                o.age = null;
            }
            out.add(o);
        }
        String restore = t.config.get(TargetConfig.RESTORE_STORAGE);
        if (restore != null) {
            Set<String> seen = new HashSet<>();
            for (PveOps.Node n : PveOps.nodes(pve)) {
                if (!n.online) {
                    continue;
                }
                List<PveOps.Volume> vols;
                try {
                    vols = PveOps.volumes(pve, n.name, restore);
                } catch (RuntimeException e) {
                    continue;
                }
                for (PveOps.Volume v : vols) {
                    boolean labName = PveOps.prefixed(v.name);
                    boolean labVmid = v.vmid != null && PveOps.inRange(v.vmid, min, max) && !present.contains(v.vmid);
                    String ext = "rbd:" + t.id + ":" + n.name + ":" + restore + ":" + v.name;
                    if (!(labName || labVmid) || owned.contains(ext) || !seen.add(v.volid)) {
                        continue;
                    }
                    OrphanRef o = new OrphanRef();
                    o.id = ext;
                    o.kind = "rbd_image";
                    o.extRef = ext;
                    o.target = t.name;
                    o.allMarkers = false;
                    o.reason = "Disk image " + v.volid + " has the " + (labName ? "name prefix" : "lab VMID " + v.vmid + " with no VM") + " and belongs to no live run; "
                            + "images are alert-only for the sweeper";
                    out.add(o);
                }
            }
        }
    }

    private void scanSource(SourceRef s, Set<String> owned, List<OrphanRef> out) {
        VeeamApi api = veeams.open(s);
        for (VeeamApi.PluginSession ps : api.sessions(200)) {
            String hay = (ps.name == null ? "" : ps.name) + " " + (ps.description == null ? "" : ps.description);
            boolean live = !"Finished".equalsIgnoreCase(ps.state) && !"Stopped".equalsIgnoreCase(ps.state);
            if (!live || !LAB_SESSION.matcher(hay).find()) {
                continue;
            }
            boolean restore = ps.type != null && ps.type.toLowerCase().contains("restore") && !ps.type.toLowerCase().contains("instant");
            String ext = (restore ? "rss:" : "irs:") + s.id + ":" + ps.id;
            if (owned.contains(ext)) {
                continue;
            }
            OrphanRef o = new OrphanRef();
            o.id = ext;
            o.kind = restore ? "veeam_restore_session" : "veeam_ir_session";
            o.extRef = ext;
            o.target = s.name;
            o.allMarkers = false;
            o.reason = "Veeam session " + ps.name + " (" + ps.state + ") has a lab name and belongs to no live run; sessions are alert-only for the sweeper";
            out.add(o);
        }
    }

    @Override
    public boolean purge(OrphanRef orphan) {
        return reaper.delete(orphan.kind, orphan.extRef);
    }
}
