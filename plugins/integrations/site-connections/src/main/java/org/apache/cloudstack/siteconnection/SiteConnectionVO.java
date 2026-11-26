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
package org.apache.cloudstack.siteconnection;

import java.util.Date;
import java.util.UUID;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.EnumType;
import javax.persistence.Enumerated;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.Temporal;
import javax.persistence.TemporalType;

import org.apache.cloudstack.api.Identity;
import org.apache.cloudstack.api.InternalIdentity;

import com.cloud.utils.db.GenericDao;

/** One carrier data service at a customer site, mirrored from the carrier and owned by a domain. */
@Entity
@Table(name = "site_connection")
public class SiteConnectionVO implements Identity, InternalIdentity {
    public enum Assignment { NONE, TAG, MANUAL }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private long id;

    @Column(name = "uuid")
    private String uuid;

    @Column(name = "provider_id")
    private long providerId;

    @Column(name = "external_id")
    private String externalId;

    @Column(name = "name")
    private String name;

    @Column(name = "connection_type")
    private String connectionType;

    @Column(name = "access_type")
    private String accessType;

    @Column(name = "technology")
    private String technology;

    @Column(name = "status")
    private String status;

    @Column(name = "plan_name")
    private String planName;

    @Column(name = "speed_down")
    private Integer speedDown;

    @Column(name = "speed_up")
    private Integer speedUp;

    @Column(name = "service_identifier")
    private String serviceIdentifier;

    @Column(name = "location_id")
    private String locationId;

    @Column(name = "address")
    private String address;

    /** Carrier tags, newline separated. */
    @Column(name = "tags")
    private String tags;

    /** Carrier IP addresses as JSON [{ip,type,rdns}]. */
    @Column(name = "ip_addresses")
    private String ipAddresses;

    /** Carrier-specific fields as a JSON object (SLA, NTD, VLAN, VRF, headend...). */
    @Column(name = "details", length = 16777215)
    private String details;

    @Column(name = "domain_id")
    private Long domainId;

    @Column(name = "assignment")
    @Enumerated(EnumType.STRING)
    private Assignment assignment = Assignment.NONE;

    @Column(name = "assignment_note")
    private String assignmentNote;

    @Column(name = "last_synced")
    @Temporal(TemporalType.TIMESTAMP)
    private Date lastSynced;

    @Column(name = GenericDao.CREATED_COLUMN)
    @Temporal(TemporalType.TIMESTAMP)
    private Date created;

    @Column(name = GenericDao.REMOVED_COLUMN)
    @Temporal(TemporalType.TIMESTAMP)
    private Date removed;

    public SiteConnectionVO() {
        uuid = UUID.randomUUID().toString();
        created = new Date();
    }

    public SiteConnectionVO(long providerId, String externalId) {
        this();
        this.providerId = providerId;
        this.externalId = externalId;
    }

    @Override
    public long getId() { return id; }
    @Override
    public String getUuid() { return uuid; }
    public long getProviderId() { return providerId; }
    public String getExternalId() { return externalId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getConnectionType() { return connectionType; }
    public void setConnectionType(String connectionType) { this.connectionType = connectionType; }
    public String getAccessType() { return accessType; }
    public void setAccessType(String accessType) { this.accessType = accessType; }
    public String getTechnology() { return technology; }
    public void setTechnology(String technology) { this.technology = technology; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPlanName() { return planName; }
    public void setPlanName(String planName) { this.planName = planName; }
    public Integer getSpeedDown() { return speedDown; }
    public void setSpeedDown(Integer speedDown) { this.speedDown = speedDown; }
    public Integer getSpeedUp() { return speedUp; }
    public void setSpeedUp(Integer speedUp) { this.speedUp = speedUp; }
    public String getServiceIdentifier() { return serviceIdentifier; }
    public void setServiceIdentifier(String serviceIdentifier) { this.serviceIdentifier = serviceIdentifier; }
    public String getLocationId() { return locationId; }
    public void setLocationId(String locationId) { this.locationId = locationId; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getTags() { return tags; }
    public void setTags(String tags) { this.tags = tags; }
    public String getIpAddresses() { return ipAddresses; }
    public void setIpAddresses(String ipAddresses) { this.ipAddresses = ipAddresses; }
    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }
    public Long getDomainId() { return domainId; }
    public void setDomainId(Long domainId) { this.domainId = domainId; }
    public Assignment getAssignment() { return assignment == null ? Assignment.NONE : assignment; }
    public void setAssignment(Assignment assignment) { this.assignment = assignment; }
    public String getAssignmentNote() { return assignmentNote; }
    public void setAssignmentNote(String assignmentNote) { this.assignmentNote = assignmentNote; }
    public Date getLastSynced() { return lastSynced; }
    public void setLastSynced(Date lastSynced) { this.lastSynced = lastSynced; }
    public Date getCreated() { return created; }
    public Date getRemoved() { return removed; }
    public void setRemoved(Date removed) { this.removed = removed; }

    @Override
    public String toString() {
        return String.format("SiteConnection {id=%d, external=%s, name='%s'}", id, externalId, name);
    }
}
