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
import java.util.ArrayList;
import java.util.List;

/** One thing that happened in CloudStack: an alert row, an event row or a state change, with whatever entity the source could resolve. */
public class Signal {
    private final String source;
    private final String sourceId;
    private final String name;
    private final String subject;
    private final String content;
    private final Instant created;
    private String level;
    private String entityType;
    private String entityUuid;
    private String entityName;
    private Long domainId;
    private Long accountId;
    private String domainUuid;
    private String zone;
    private final List<String[]> scopes = new ArrayList<>();

    public Signal(String source, String sourceId, String name, String subject, String content, Instant created) {
        this.source = source;
        this.sourceId = sourceId;
        this.name = name;
        this.subject = subject;
        this.content = content;
        this.created = created;
    }

    public String getSource() {
        return source;
    }

    public String getSourceId() {
        return sourceId;
    }

    public String getName() {
        return name;
    }

    public String getSubject() {
        return subject;
    }

    public String getContent() {
        return content;
    }

    public Instant getCreated() {
        return created;
    }

    public String getLevel() {
        return level;
    }

    public Signal setLevel(String level) {
        this.level = level;
        return this;
    }

    public String getEntityType() {
        return entityType;
    }

    public String getEntityUuid() {
        return entityUuid;
    }

    public String getEntityName() {
        return entityName;
    }

    public Signal entity(String type, String uuid, String name) {
        this.entityType = type;
        this.entityUuid = uuid;
        this.entityName = name;
        return this;
    }

    public Long getDomainId() {
        return domainId;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getDomainUuid() {
        return domainUuid;
    }

    public Signal owner(Long domainId, String domainUuid, Long accountId) {
        this.domainId = domainId;
        this.domainUuid = domainUuid;
        this.accountId = accountId;
        return this;
    }

    public String getZone() {
        return zone;
    }

    public Signal setZone(String zone) {
        this.zone = zone;
        return this;
    }

    /** Maintenance scopes, narrowest first, as {@code {scope, uuid}} pairs (resource, host, cluster, pod, zone, domain). */
    public List<String[]> getScopes() {
        return scopes;
    }

    public Signal scope(String scope, String uuid) {
        if (uuid != null) {
            scopes.add(new String[] {scope, uuid});
        }
        return this;
    }

    @Override
    public String toString() {
        return source + ":" + sourceId + " " + name;
    }
}
