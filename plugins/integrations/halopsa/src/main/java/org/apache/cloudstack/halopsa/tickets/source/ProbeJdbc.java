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

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.Probe;
import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Rule;

/** State-based recovery: a host is Up and Enabled, a VM is Running. An entity that cannot be found answers null (unknown), never "recovered". */
public class ProbeJdbc implements Probe {
    @Override
    public Boolean recovered(Rule rule, Link link) {
        if (link.getResourceUuid() == null) {
            return null;
        }
        switch (rule.getProbe()) {
            case "host_up": {
                Row r = HaloDb.queryOne("SELECT status, resource_state FROM cloud.host WHERE uuid = ? AND removed IS NULL", link.getResourceUuid());
                return r == null ? null : "Up".equals(r.str("status")) && "Enabled".equals(r.str("resource_state"));
            }
            case "vm_running": {
                Row r = HaloDb.queryOne("SELECT state FROM cloud.vm_instance WHERE uuid = ?", link.getResourceUuid());
                return r == null ? null : "Running".equals(r.str("state"));
            }
            default:
                return null;
        }
    }
}
