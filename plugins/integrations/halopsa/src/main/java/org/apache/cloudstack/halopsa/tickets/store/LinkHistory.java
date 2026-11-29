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
package org.apache.cloudstack.halopsa.tickets.store;

import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.tickets.engine.Ports.History;
import org.apache.cloudstack.halopsa.tickets.model.Link;

/** Writes the History rows of a ticket link: under the resource it is about (the VM's Halo tab) and under the Halo ticket itself. */
public class LinkHistory implements History {
    private final HistoryService history;

    public LinkHistory(HistoryService history) {
        this.history = history;
    }

    @Override
    public void record(Link link, String event, String description) {
        if (link.getResourceType() != null && link.getResourceUuid() != null) {
            history.record(link.getResourceType(), link.getResourceUuid(), Feature.TICKETS, event, description, null, null);
        }
        history.record("Ticket", link.getHaloTicketId() != null ? link.getHaloTicketId().toString() : link.getDedupeKey(), Feature.TICKETS, event, description, null, null);
    }
}
