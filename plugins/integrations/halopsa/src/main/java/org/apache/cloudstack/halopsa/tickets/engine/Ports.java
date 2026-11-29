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
package org.apache.cloudstack.halopsa.tickets.engine;

import java.time.Instant;
import java.util.List;

import org.apache.cloudstack.halopsa.tickets.model.Link;
import org.apache.cloudstack.halopsa.tickets.model.Outcome;
import org.apache.cloudstack.halopsa.tickets.model.Rule;
import org.apache.cloudstack.halopsa.tickets.model.Signal;
import org.apache.cloudstack.halopsa.tickets.model.Target;

/** The seams of the {@link RuleEngine}: everything that touches the database, CloudStack or Halo sits behind one of these, so the rules are testable alone. */
public final class Ports {
    private Ports() {
    }

    public interface LinkStore {
        /** The open link of a dedupe key, or null. At most one exists. */
        Link findOpen(String key);

        Link insert(Link link);

        void update(Link link);

        List<Link> openLinks();

        /** Links created for a client since {@code since} (flood control). */
        int countCreatedSince(long clientId, Instant since);

        void recordSignal(Signal signal, String key, Rule rule, Outcome outcome, String detail, Instant now);
    }

    public interface Targets {
        /** Fills in the entity (uuid, name, owner domain, maintenance scopes) the rule's {@code entity_type} and {@code entity_regex} point at. */
        void enrich(Rule rule, Signal signal);

        Target resolve(Rule rule, Signal signal);
    }

    public interface Maintenance {
        boolean active(Signal signal, Instant now);
    }

    /** Reads the live state of an entity for state-based recovery: TRUE recovered, FALSE still faulty, null unknown (never acts). */
    public interface Probe {
        Boolean recovered(Rule rule, Link link);
    }

    /** What happened to a create request. */
    public static class CreateResult {
        public enum Kind { CREATED, DRY_RUN, PENDING }

        private final Kind kind;
        private final Long ticketId;
        private final String message;

        public CreateResult(Kind kind, Long ticketId, String message) {
            this.kind = kind;
            this.ticketId = ticketId;
            this.message = message;
        }

        public Kind getKind() {
            return kind;
        }

        public Long getTicketId() {
            return ticketId;
        }

        public String getMessage() {
            return message;
        }
    }

    public enum ResolveResult { RESOLVED, DRY_RUN, LEFT_OPEN_NOTED, CLOSED_IN_HALO, FAILED }

    /** Halo writes for alert tickets. Implementations go through the HaloWriter, so dry-run and the outbox apply. */
    public interface TicketOps {
        CreateResult create(Rule rule, Target target, Signal signal, String key, String summary, String details, boolean customerVisible);

        /** Adds a note to the link's ticket (private unless {@code visible}); a link without a ticket id is a no-op. */
        void addNote(Link link, String note, boolean visible);

        /** Resolves the ticket if nobody worked on it, else leaves it open with a private note. */
        ResolveResult resolve(Link link, Rule rule, String reason);
    }

    /** Per-object History. */
    public interface History {
        void record(Link link, String event, String description);
    }
}
