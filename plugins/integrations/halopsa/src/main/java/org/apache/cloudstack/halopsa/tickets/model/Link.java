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
package org.apache.cloudstack.halopsa.tickets.model;

import java.time.Instant;

/** One row of {@code halo_ticket_link}: a Halo ticket (or one still to be created) tied to a dedupe key. */
public class Link {
    public static final String OPEN = "open";
    public static final String RESOLVED_BY_PLUGIN = "resolved_by_plugin";
    public static final String CLOSED_IN_HALO = "closed_in_halo";
    public static final String EXPIRED = "expired";

    private long id;
    private String uuid;
    private String dedupeKey;
    private Long haloTicketId;
    private long haloClientId;
    private Long ruleId;
    private String origin = "alert";
    private String resourceType;
    private String resourceUuid;
    private boolean customerVisible;
    private String summary;
    private String state = OPEN;
    private int occurrenceCount = 1;
    private Instant firstSeen;
    private Instant lastSeen;
    private Instant lastNote;
    private Instant resolved;
    private int createAttempts;

    public long getId() {
        return id;
    }

    public Link setId(long id) {
        this.id = id;
        return this;
    }

    public String getUuid() {
        return uuid;
    }

    public Link setUuid(String uuid) {
        this.uuid = uuid;
        return this;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public Link setDedupeKey(String dedupeKey) {
        this.dedupeKey = dedupeKey;
        return this;
    }

    /** {@code null} while the ticket has not been created in Halo (dry-run, or a create that has not been confirmed). */
    public Long getHaloTicketId() {
        return haloTicketId;
    }

    public Link setHaloTicketId(Long haloTicketId) {
        this.haloTicketId = haloTicketId;
        return this;
    }

    public long getHaloClientId() {
        return haloClientId;
    }

    public Link setHaloClientId(long haloClientId) {
        this.haloClientId = haloClientId;
        return this;
    }

    public Long getRuleId() {
        return ruleId;
    }

    public Link setRuleId(Long ruleId) {
        this.ruleId = ruleId;
        return this;
    }

    public String getOrigin() {
        return origin;
    }

    public Link setOrigin(String origin) {
        this.origin = origin;
        return this;
    }

    public String getResourceType() {
        return resourceType;
    }

    public Link setResourceType(String resourceType) {
        this.resourceType = resourceType;
        return this;
    }

    public String getResourceUuid() {
        return resourceUuid;
    }

    public Link setResourceUuid(String resourceUuid) {
        this.resourceUuid = resourceUuid;
        return this;
    }

    public boolean isCustomerVisible() {
        return customerVisible;
    }

    public Link setCustomerVisible(boolean customerVisible) {
        this.customerVisible = customerVisible;
        return this;
    }

    public String getSummary() {
        return summary;
    }

    public Link setSummary(String summary) {
        this.summary = summary;
        return this;
    }

    public String getState() {
        return state;
    }

    public Link setState(String state) {
        this.state = state;
        return this;
    }

    public int getOccurrenceCount() {
        return occurrenceCount;
    }

    public Link setOccurrenceCount(int occurrenceCount) {
        this.occurrenceCount = occurrenceCount;
        return this;
    }

    public Instant getFirstSeen() {
        return firstSeen;
    }

    public Link setFirstSeen(Instant firstSeen) {
        this.firstSeen = firstSeen;
        return this;
    }

    public Instant getLastSeen() {
        return lastSeen;
    }

    public Link setLastSeen(Instant lastSeen) {
        this.lastSeen = lastSeen;
        return this;
    }

    public Instant getLastNote() {
        return lastNote;
    }

    public Link setLastNote(Instant lastNote) {
        this.lastNote = lastNote;
        return this;
    }

    public Instant getResolved() {
        return resolved;
    }

    public Link setResolved(Instant resolved) {
        this.resolved = resolved;
        return this;
    }

    public int getCreateAttempts() {
        return createAttempts;
    }

    public Link setCreateAttempts(int createAttempts) {
        this.createAttempts = createAttempts;
        return this;
    }

    public boolean isOpen() {
        return OPEN.equals(state);
    }
}
