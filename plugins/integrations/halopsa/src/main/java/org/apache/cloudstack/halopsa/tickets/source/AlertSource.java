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
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.tickets.model.Signal;

/** Reads the CloudStack {@code alert} and {@code event} tables by id watermark (DESIGN section 8.1): no event bus, so nothing runs on a publishing thread and a restart loses nothing. */
public class AlertSource {
    public static final String ALERT_STREAM_CURSOR_PREFIX = "alert:";

    public long maxAlertId() {
        Row r = HaloDb.queryOne("SELECT COALESCE(MAX(id), 0) AS m FROM cloud.alert");
        return r == null ? 0 : r.lng("m", 0);
    }

    /** The highest alert id created before {@code before}: the watermark for "ignore everything older than the start-up grace". */
    public long maxAlertIdBefore(Instant before) {
        Row r = HaloDb.queryOne("SELECT COALESCE(MAX(id), 0) AS m FROM cloud.alert WHERE created < ?", before);
        return r == null ? 0 : r.lng("m", 0);
    }

    public List<Signal> alertsAfter(long afterId, int limit) {
        List<Signal> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT a.id, a.type, a.name, a.subject, a.content, a.created, dc.name AS zone_name, dc.uuid AS zone_uuid, p.uuid AS pod_uuid, c.uuid AS cluster_uuid "
                + "FROM cloud.alert a LEFT JOIN cloud.data_center dc ON dc.id = a.data_center_id LEFT JOIN cloud.host_pod_ref p ON p.id = a.pod_id "
                + "LEFT JOIN cloud.cluster c ON c.id = a.cluster_id WHERE a.id > ? ORDER BY a.id LIMIT ?", afterId, limit)) {
            String name = r.str("name") != null ? r.str("name") : "TYPE:" + r.str("type");
            Signal s = new Signal("alert", Long.toString(r.lng("id", 0)), name, r.str("subject"), r.str("content"), r.instant("created")).setZone(r.str("zone_name"));
            s.scope("cluster", r.str("cluster_uuid")).scope("pod", r.str("pod_uuid")).scope("zone", r.str("zone_uuid"));
            out.add(s);
        }
        return out;
    }

    public long maxEventId() {
        Row r = HaloDb.queryOne("SELECT COALESCE(MAX(id), 0) AS m FROM cloud.event");
        return r == null ? 0 : r.lng("m", 0);
    }

    public long maxEventIdBefore(Instant before) {
        Row r = HaloDb.queryOne("SELECT COALESCE(MAX(id), 0) AS m FROM cloud.event WHERE created < ?", before);
        return r == null ? 0 : r.lng("m", 0);
    }

    /** Completed error-level events only; the rules narrow them further. The entity is the VM named by {@code resource_id} when the resource type says so. */
    public List<Signal> eventsAfter(long afterId, int limit) {
        List<Signal> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT e.id, e.type, e.level, e.description, e.created, e.resource_id, e.resource_type, e.domain_id, e.account_id FROM cloud.event e "
                + "WHERE e.id > ? AND e.level = 'ERROR' AND e.state = 'Completed' ORDER BY e.id LIMIT ?", afterId, limit)) {
            Signal s = new Signal("event", Long.toString(r.lng("id", 0)), r.str("type"), r.str("description"), r.str("description"), r.instant("created")).setLevel(r.str("level"));
            String rt = r.str("resource_type");
            if (r.lng("resource_id") != null && r.lng("resource_id", 0) > 0 && ("VirtualMachine".equals(rt) || "Instance".equals(rt))) {
                Row vm = HaloDb.queryOne("SELECT v.uuid, v.name, v.domain_id, v.account_id, d.uuid AS domain_uuid FROM cloud.vm_instance v JOIN cloud.domain d ON d.id = v.domain_id WHERE v.id = ?", r.lng("resource_id"));
                if (vm != null) {
                    s.entity("vm", vm.str("uuid"), vm.str("name")).owner(vm.lng("domain_id"), vm.str("domain_uuid"), vm.lng("account_id"));
                }
            } else {
                s.owner(r.lng("domain_id"), null, r.lng("account_id"));
            }
            out.add(s);
        }
        return out;
    }
}
