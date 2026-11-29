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
package org.apache.cloudstack.halopsa.spi;

import java.time.Instant;

/** One row of the dated customer mapping. Rows are never edited: they are ended ({@code validTo}) or voided. */
public class MappingRow {
    public enum Scope { DOMAIN, PROJECT, RESOURCE }

    private long id;
    private String uuid;
    private long haloClientId;
    private String haloClientName;
    private Scope scope;
    private Long domainId;
    private String domainUuid;
    private String projectUuid;
    private String resourceType;
    private String resourceUuid;
    private ServiceClass serviceClass = ServiceClass.CUSTOMER;
    private boolean billable = true;
    private Long haloSiteId;
    private Long haloRecurringInvoiceId;
    private Instant validFrom;
    private Instant validTo;
    private boolean voided;
    private String note;

    public long getId() {
        return id;
    }

    public MappingRow setId(long id) {
        this.id = id;
        return this;
    }

    public String getUuid() {
        return uuid;
    }

    public MappingRow setUuid(String uuid) {
        this.uuid = uuid;
        return this;
    }

    public long getHaloClientId() {
        return haloClientId;
    }

    public MappingRow setHaloClientId(long haloClientId) {
        this.haloClientId = haloClientId;
        return this;
    }

    public String getHaloClientName() {
        return haloClientName;
    }

    public MappingRow setHaloClientName(String haloClientName) {
        this.haloClientName = haloClientName;
        return this;
    }

    public Scope getScope() {
        return scope;
    }

    public MappingRow setScope(Scope scope) {
        this.scope = scope;
        return this;
    }

    public Long getDomainId() {
        return domainId;
    }

    public MappingRow setDomainId(Long domainId) {
        this.domainId = domainId;
        return this;
    }

    public String getDomainUuid() {
        return domainUuid;
    }

    public MappingRow setDomainUuid(String domainUuid) {
        this.domainUuid = domainUuid;
        return this;
    }

    public String getProjectUuid() {
        return projectUuid;
    }

    public MappingRow setProjectUuid(String projectUuid) {
        this.projectUuid = projectUuid;
        return this;
    }

    public String getResourceType() {
        return resourceType;
    }

    public MappingRow setResourceType(String resourceType) {
        this.resourceType = resourceType;
        return this;
    }

    public String getResourceUuid() {
        return resourceUuid;
    }

    public MappingRow setResourceUuid(String resourceUuid) {
        this.resourceUuid = resourceUuid;
        return this;
    }

    public ServiceClass getServiceClass() {
        return serviceClass;
    }

    public MappingRow setServiceClass(ServiceClass serviceClass) {
        this.serviceClass = serviceClass;
        return this;
    }

    public boolean isBillable() {
        return billable;
    }

    public MappingRow setBillable(boolean billable) {
        this.billable = billable;
        return this;
    }

    public Long getHaloSiteId() {
        return haloSiteId;
    }

    public MappingRow setHaloSiteId(Long haloSiteId) {
        this.haloSiteId = haloSiteId;
        return this;
    }

    public Long getHaloRecurringInvoiceId() {
        return haloRecurringInvoiceId;
    }

    public MappingRow setHaloRecurringInvoiceId(Long haloRecurringInvoiceId) {
        this.haloRecurringInvoiceId = haloRecurringInvoiceId;
        return this;
    }

    public Instant getValidFrom() {
        return validFrom;
    }

    public MappingRow setValidFrom(Instant validFrom) {
        this.validFrom = validFrom;
        return this;
    }

    /** Exclusive end of the window; {@code null} = open. */
    public Instant getValidTo() {
        return validTo;
    }

    public MappingRow setValidTo(Instant validTo) {
        this.validTo = validTo;
        return this;
    }

    public boolean isVoided() {
        return voided;
    }

    public MappingRow setVoided(boolean voided) {
        this.voided = voided;
        return this;
    }

    public String getNote() {
        return note;
    }

    public MappingRow setNote(String note) {
        this.note = note;
        return this;
    }

    /** Validity window {@code [validFrom, validTo)} at instant {@code t}; voided rows are never valid. */
    public boolean isValidAt(Instant t) {
        return !voided && !t.isBefore(validFrom) && (validTo == null || t.isBefore(validTo));
    }
}
