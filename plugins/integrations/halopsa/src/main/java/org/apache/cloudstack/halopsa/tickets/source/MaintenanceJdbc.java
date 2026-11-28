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
package org.apache.cloudstack.halopsa.tickets.source;

import java.time.Instant;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.Maintenance;
import org.apache.cloudstack.halopsa.tickets.model.Signal;

/**
 * Is a signal silenced (DESIGN section 8.3): an active maintenance window for any scope of the signal (resource, host, cluster, pod, zone, domain) or a
 * global one; a host in CloudStack Maintenance; a site connection inside a carrier maintenance window.
 */
public class MaintenanceJdbc implements Maintenance {

    public static boolean globalActive(Instant now) {
        Row r = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.halo_maintenance_window WHERE removed IS NULL AND scope = 'global' AND starts <= ? AND ends > ?", now, now);
        return r != null && r.lng("n", 0) > 0;
    }

    @Override
    public boolean active(Signal s, Instant now) {
        if (globalActive(now)) {
            return true;
        }
        for (String[] sc : s.getScopes()) {
            Row r = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.halo_maintenance_window WHERE removed IS NULL AND scope = ? AND scope_uuid = ? AND starts <= ? AND ends > ?", sc[0], sc[1], now, now);
            if (r != null && r.lng("n", 0) > 0) {
                return true;
            }
        }
        if ("host".equals(s.getEntityType()) && s.getEntityUuid() != null) {
            Row h = HaloDb.queryOne("SELECT resource_state FROM cloud.host WHERE uuid = ?", s.getEntityUuid());
            if (h != null && h.str("resource_state") != null && h.str("resource_state").matches("(?i)Maintenance|PrepareForMaintenance|ErrorInMaintenance")) {
                return true;
            }
        }
        if ("siteconnection".equals(s.getEntityType()) && s.getEntityUuid() != null) {
            Row m = HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.site_connection_maintenance sm JOIN cloud.site_connection c ON c.id = sm.connection_id WHERE c.uuid = ? AND sm.removed IS NULL "
                    + "AND sm.start_time <= ? AND (sm.end_time IS NULL OR sm.end_time > ?)", s.getEntityUuid(), now, now);
            return m != null && m.lng("n", 0) > 0;
        }
        return false;
    }
}
