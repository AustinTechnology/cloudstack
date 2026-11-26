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
package org.apache.cloudstack.siteconnection.api.response;

import java.util.Date;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

public class SiteConnectionResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the connection")
    private String id;

    @SerializedName("name")
    @Param(description = "Carrier service name (alias)")
    private String name;

    @SerializedName("externalid")
    @Param(description = "Carrier service ID")
    private String externalId;

    @SerializedName("providerid")
    @Param(description = "ID of the carrier account")
    private String providerId;

    @SerializedName("providername")
    @Param(description = "Name of the carrier account")
    private String providerName;

    @SerializedName("providertype")
    @Param(description = "Carrier type, e.g. carbon")
    private String providerType;

    @SerializedName("type")
    @Param(description = "INTERNET, MPLS or L2")
    private String type;

    @SerializedName("accesstype")
    @Param(description = "Carrier access product, e.g. nbn or nbnee")
    private String accessType;

    @SerializedName("technology")
    @Param(description = "Access technology, e.g. Fibre, FTTN, FTTC, Enterprise Ethernet")
    private String technology;

    @SerializedName("status")
    @Param(description = "Carrier service status")
    private String status;

    @SerializedName("planname")
    @Param(description = "Current plan or SKU")
    private String planName;

    @SerializedName("speeddown")
    @Param(description = "Download speed in Mbps")
    private Integer speedDown;

    @SerializedName("speedup")
    @Param(description = "Upload speed in Mbps")
    private Integer speedUp;

    @SerializedName("serviceidentifier")
    @Param(description = "Carrier circuit ID (AVC/OVC)")
    private String serviceIdentifier;

    @SerializedName("locationid")
    @Param(description = "NBN location ID (LocID)")
    private String locationId;

    @SerializedName("address")
    @Param(description = "Service address")
    private String address;

    @SerializedName("tags")
    @Param(description = "Carrier tags on the service")
    private List<String> tags;

    @SerializedName("ipaddresses")
    @Param(description = "IP addresses on the service")
    private List<SiteConnectionIpResponse> ipAddresses;

    @SerializedName("primaryip")
    @Param(description = "First IP address, for list views")
    private String primaryIp;

    @SerializedName("details")
    @Param(description = "Carrier-specific fields (SLA, NTD, VLAN, VRF, headend...)")
    private Map<String, String> details;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domainName;

    @SerializedName("domainpath")
    @Param(description = "Path of the owning domain")
    private String domainPath;

    @SerializedName("assignment")
    @Param(description = "How the domain was set: NONE, TAG or MANUAL")
    private String assignment;

    @SerializedName("assignmentnote")
    @Param(description = "Why the connection is or is not assigned")
    private String assignmentNote;

    @SerializedName("lastsynced")
    @Param(description = "When the carrier record was last read")
    private Date lastSynced;

    @SerializedName("created")
    @Param(description = "When CloudStack first saw the connection")
    private Date created;

    @SerializedName("state")
    @Param(description = "Live state: Connected, Down, Issue, Maintenance, Unknown or Inactive")
    private String state;

    @SerializedName("statereason")
    @Param(description = "Why the connection is in this state")
    private String stateReason;

    @SerializedName("statechanged")
    @Param(description = "When the state last changed")
    private Date stateChanged;

    @SerializedName("sessionconnected")
    @Param(description = "Carrier session check result")
    private Boolean sessionConnected;

    @SerializedName("lastconnected")
    @Param(description = "When the carrier last reported the session up")
    private Date lastConnected;

    @SerializedName("pingok")
    @Param(description = "Whether the last ping from the management server was answered")
    private Boolean pingOk;

    @SerializedName("pingrtt")
    @Param(description = "Last ping round-trip time in ms")
    private Double pingRtt;

    @SerializedName("lastpingok")
    @Param(description = "When ping last answered")
    private Date lastPingOk;

    @SerializedName("pingtarget")
    @Param(description = "Address that is pinged")
    private String pingTarget;

    @SerializedName("preferping")
    @Param(description = "Check the carrier session less often while ping answers")
    private Boolean preferPing;

    @SerializedName("ipv6address")
    @Param(description = "IPv6 WAN address (IA_NA)")
    private String ipv6Address;

    @SerializedName("ipv6prefix")
    @Param(description = "Delegated IPv6 prefix (IA_PD)")
    private String ipv6Prefix;

    @SerializedName("nextmaintenance")
    @Param(description = "Current or next carrier outage or maintenance")
    private String nextMaintenance;

    @SerializedName("nextmaintenancestart")
    @Param(description = "Start of the current or next maintenance")
    private Date nextMaintenanceStart;

    @SerializedName("nextmaintenanceend")
    @Param(description = "End of the current or next maintenance")
    private Date nextMaintenanceEnd;

    public SiteConnectionResponse() {
        setObjectName("siteconnection");
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setProviderId(String providerId) {
        this.providerId = providerId;
    }

    public String getProviderId() {
        return providerId;
    }

    public void setProviderName(String providerName) {
        this.providerName = providerName;
    }

    public String getProviderName() {
        return providerName;
    }

    public void setProviderType(String providerType) {
        this.providerType = providerType;
    }

    public String getProviderType() {
        return providerType;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getType() {
        return type;
    }

    public void setAccessType(String accessType) {
        this.accessType = accessType;
    }

    public String getAccessType() {
        return accessType;
    }

    public void setTechnology(String technology) {
        this.technology = technology;
    }

    public String getTechnology() {
        return technology;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getStatus() {
        return status;
    }

    public void setPlanName(String planName) {
        this.planName = planName;
    }

    public String getPlanName() {
        return planName;
    }

    public void setSpeedDown(Integer speedDown) {
        this.speedDown = speedDown;
    }

    public Integer getSpeedDown() {
        return speedDown;
    }

    public void setSpeedUp(Integer speedUp) {
        this.speedUp = speedUp;
    }

    public Integer getSpeedUp() {
        return speedUp;
    }

    public void setServiceIdentifier(String serviceIdentifier) {
        this.serviceIdentifier = serviceIdentifier;
    }

    public String getServiceIdentifier() {
        return serviceIdentifier;
    }

    public void setLocationId(String locationId) {
        this.locationId = locationId;
    }

    public String getLocationId() {
        return locationId;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getAddress() {
        return address;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public List<String> getTags() {
        return tags;
    }

    public void setIpAddresses(List<SiteConnectionIpResponse> ipAddresses) {
        this.ipAddresses = ipAddresses;
    }

    public List<SiteConnectionIpResponse> getIpAddresses() {
        return ipAddresses;
    }

    public void setPrimaryIp(String primaryIp) {
        this.primaryIp = primaryIp;
    }

    public String getPrimaryIp() {
        return primaryIp;
    }

    public void setDetails(Map<String, String> details) {
        this.details = details;
    }

    public Map<String, String> getDetails() {
        return details;
    }

    public void setDomainId(String domainId) {
        this.domainId = domainId;
    }

    public String getDomainId() {
        return domainId;
    }

    public void setDomainName(String domainName) {
        this.domainName = domainName;
    }

    public String getDomainName() {
        return domainName;
    }

    public void setDomainPath(String domainPath) {
        this.domainPath = domainPath;
    }

    public String getDomainPath() {
        return domainPath;
    }

    public void setAssignment(String assignment) {
        this.assignment = assignment;
    }

    public String getAssignment() {
        return assignment;
    }

    public void setAssignmentNote(String assignmentNote) {
        this.assignmentNote = assignmentNote;
    }

    public String getAssignmentNote() {
        return assignmentNote;
    }

    public void setLastSynced(Date lastSynced) {
        this.lastSynced = lastSynced;
    }

    public Date getLastSynced() {
        return lastSynced;
    }

    public void setCreated(Date created) {
        this.created = created;
    }

    public Date getCreated() {
        return created;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getState() {
        return state;
    }

    public void setStateReason(String stateReason) {
        this.stateReason = stateReason;
    }

    public String getStateReason() {
        return stateReason;
    }

    public void setStateChanged(Date stateChanged) {
        this.stateChanged = stateChanged;
    }

    public Date getStateChanged() {
        return stateChanged;
    }

    public void setSessionConnected(Boolean sessionConnected) {
        this.sessionConnected = sessionConnected;
    }

    public Boolean getSessionConnected() {
        return sessionConnected;
    }

    public void setLastConnected(Date lastConnected) {
        this.lastConnected = lastConnected;
    }

    public Date getLastConnected() {
        return lastConnected;
    }

    public void setPingOk(Boolean pingOk) {
        this.pingOk = pingOk;
    }

    public Boolean getPingOk() {
        return pingOk;
    }

    public void setPingRtt(Double pingRtt) {
        this.pingRtt = pingRtt;
    }

    public Double getPingRtt() {
        return pingRtt;
    }

    public void setLastPingOk(Date lastPingOk) {
        this.lastPingOk = lastPingOk;
    }

    public Date getLastPingOk() {
        return lastPingOk;
    }

    public void setPingTarget(String pingTarget) {
        this.pingTarget = pingTarget;
    }

    public String getPingTarget() {
        return pingTarget;
    }

    public void setPreferPing(Boolean preferPing) {
        this.preferPing = preferPing;
    }

    public Boolean getPreferPing() {
        return preferPing;
    }

    public void setIpv6Address(String ipv6Address) {
        this.ipv6Address = ipv6Address;
    }

    public String getIpv6Address() {
        return ipv6Address;
    }

    public void setIpv6Prefix(String ipv6Prefix) {
        this.ipv6Prefix = ipv6Prefix;
    }

    public String getIpv6Prefix() {
        return ipv6Prefix;
    }

    public void setNextMaintenance(String nextMaintenance) {
        this.nextMaintenance = nextMaintenance;
    }

    public String getNextMaintenance() {
        return nextMaintenance;
    }

    public void setNextMaintenanceStart(Date nextMaintenanceStart) {
        this.nextMaintenanceStart = nextMaintenanceStart;
    }

    public Date getNextMaintenanceStart() {
        return nextMaintenanceStart;
    }

    public void setNextMaintenanceEnd(Date nextMaintenanceEnd) {
        this.nextMaintenanceEnd = nextMaintenanceEnd;
    }

    public Date getNextMaintenanceEnd() {
        return nextMaintenanceEnd;
    }
}
