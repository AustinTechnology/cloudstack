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
package org.apache.cloudstack.unifios.reconcile;

import java.time.Duration;
import java.time.Instant;

import javax.inject.Inject;

import org.apache.cloudstack.unifios.core.ClusterRow;
import org.apache.cloudstack.unifios.core.ControllerRow;
import org.apache.cloudstack.unifios.core.Db;
import org.apache.cloudstack.unifios.core.Db.Row;
import org.apache.cloudstack.unifios.core.Events;
import org.apache.cloudstack.unifios.core.Sql;
import org.apache.cloudstack.unifios.core.UniFiOSAlerts;
import org.apache.cloudstack.unifios.kube.KubeApi;
import org.apache.cloudstack.unifios.kube.KubeException;
import org.apache.cloudstack.unifios.kube.KubePaths;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.JsonObject;

/**
 * Purge of a retained controller (DESIGN 4.6): record the volume, flip the PV reclaim policy to Delete so the CSI driver removes the CloudStack volume,
 * delete the PVC and the namespace, verify the volume is going, then free the port and the name. The volume is never deleted by hand. Each call to
 * {@link #step} does what is next and is safe to repeat.
 */
public class Purger {
    private static final Logger LOG = LogManager.getLogger(Purger.class);
    static final Duration VOLUME_GRACE = Duration.ofHours(1);

    @Inject
    private UniFiOSAlerts alerts;

    /** Records the PVC, PV and CloudStack volume of the controller in its open retention row. Safe to call again. */
    public void recordVolume(KubeApi api, ControllerRow c) {
        Row ret = Db.queryOne(Sql.RET_OPEN, c.id);
        if (ret == null || ret.str("volume_uuid") != null) {
            return;
        }
        try {
            JsonObject pvc = api.get(KubePaths.pvc(c.namespace, "state-uos-0"));
            String pv = pvc.getAsJsonObject("spec").has("volumeName") ? pvc.getAsJsonObject("spec").get("volumeName").getAsString() : null;
            String volume = pv;
            if (pv != null) {
                JsonObject pvObj = api.get(KubePaths.pv(pv));
                JsonObject csi = pvObj.getAsJsonObject("spec").getAsJsonObject("csi");
                if (csi != null && csi.has("volumeHandle")) {
                    volume = csi.get("volumeHandle").getAsString();
                }
            }
            Db.update(Sql.RET_VOLUME, "state-uos-0", pv, volume, ret.lng("id", 0));
        } catch (KubeException e) {
            if (!e.isNotFound()) {
                throw e;
            }
        }
    }

    /** One purge step for a controller in state {@code purging}. Returns true once the controller is purged. */
    public boolean step(KubeApi api, ClusterRow cluster, ControllerRow c, Instant now) {
        Row ret = Db.queryOne(Sql.RET_OPEN, c.id);
        recordVolume(api, c);
        ret = Db.queryOne(Sql.RET_OPEN, c.id);
        String pv = ret == null ? null : ret.str("pv_name");
        String volume = ret == null ? null : ret.str("volume_uuid");
        try {
            if (pv != null) {
                JsonObject patch = new JsonObject();
                JsonObject spec = new JsonObject();
                spec.addProperty("persistentVolumeReclaimPolicy", "Delete");
                patch.add("spec", spec);
                api.mergePatch(KubePaths.pv(pv), patch);
            }
            api.delete(KubePaths.pvc(c.namespace, "state-uos-0"));
            api.delete(KubePaths.namespace(c.namespace));
        } catch (KubeException e) {
            if (!e.isNotFound()) {
                LOG.warn("Purge of {} is waiting: {}", c.name, e.getMessage());
                return false;
            }
        }
        boolean namespaceGone = namespaceGone(api, c.namespace);
        boolean volumeGone = volume == null || Db.queryOne(Sql.CS_VOLUME_PRESENT, volume).lng("n", 0) == 0;
        if (namespaceGone && volumeGone) {
            complete(c, ret, "ok");
            return true;
        }
        Instant since = c.statusSince == null ? now : c.statusSince;
        if (Duration.between(since, now).compareTo(VOLUME_GRACE) > 0 && namespaceGone) {
            String result = "error: the CloudStack volume " + volume + " is still present after an hour";
            alerts.once("purge/" + c.uuid, "UniFi OS " + c.name + " purge failed", result);
            if (ret != null) {
                Db.update(Sql.RET_RESULT, result, ret.lng("id", 0));
            }
        }
        return false;
    }

    private static boolean namespaceGone(KubeApi api, String ns) {
        try {
            api.get(KubePaths.namespace(ns));
            return false;
        } catch (KubeException e) {
            return e.isNotFound();
        }
    }

    private void complete(ControllerRow c, Row ret, String result) {
        Db.update(Sql.STUN_FREE, c.id);
        Db.update(Sql.CTL_PURGED, c.id);
        if (ret != null) {
            Db.update(Sql.RET_PURGED, result, ret.lng("id", 0));
        }
        Events.record(c.id, Events.PURGED, "Purged: the volume and namespace are gone and the name is " + ("completed".equals(c.setupState) ? "quarantined" : "free again"));
        alerts.forget("controller/" + c.uuid);
    }
}
