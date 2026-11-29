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
package org.apache.cloudstack.voice.ordering;

import java.time.Instant;
import java.util.List;

/** The mirror of one OTW port (voice-ordering.sql). Nothing from the PAF other than the portal's labels is held. */
public class PortRow {
    public long id;
    public String uuid;
    public long providerId;
    public String carrierPortId;
    /** active, inactive or completed: the OTW list the port was last seen in. */
    public String listState;
    public String description;
    public String portType;
    public String losingCarrier;
    public String numbers;
    public String status;
    public Instant statusChanged;
    public String carrierUpdated;
    public String followupDate;
    public String portDate;
    public Long domainId;
    public String completionRoutingJson;
    public Instant completionApplied;
    public String timelineJson;
    public Instant timelineRead;
    public Instant firstSeen;
    public Instant lastSeen;

    public boolean completed() {
        return "Completed".equalsIgnoreCase(status);
    }

    /** The persistence of ports; the JDBC implementation is {@link JdbcPortRepo}. */
    public interface Repo {
        PortRow find(long providerId, String carrierPortId);

        PortRow findByUuid(String uuid);

        void insert(PortRow r);

        /** Writes everything the sync owns (not the link: domain and completion routing). */
        void saveSeen(PortRow r);

        void saveTimeline(PortRow r);

        void saveLink(PortRow r);

        void markApplied(PortRow r);

        List<PortRow> list(Long domainId);

        /** Completed ports linked to a domain whose completion step has not finished (retried every sync). */
        List<PortRow> pendingCompletion(long providerId);

        /** Ports without numbers yet (details not read), newest first. */
        List<PortRow> withoutNumbers(long providerId, int limit);
    }
}
