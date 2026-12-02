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
package org.apache.cloudstack.storage.sharedfs.smb.core.api.response;

import java.util.Date;

import org.apache.cloudstack.api.BaseResponse;

import com.cloud.serializer.Param;
import com.google.gson.annotations.SerializedName;

/** A file server: the shared filesystem (the stock id and state) with its SMB detail. */
public class FileServerResponse extends BaseResponse {
    @SerializedName("id")
    @Param(description = "ID of the file server; the same ID the stock shared filesystem commands take")
    private String id;

    @SerializedName("name")
    @Param(description = "Name")
    private String name;

    @SerializedName("description")
    @Param(description = "Description")
    private String description;

    @SerializedName("state")
    @Param(description = "State of the shared filesystem")
    private String state;

    @SerializedName("account")
    @Param(description = "Owning account")
    private String account;

    @SerializedName("domainid")
    @Param(description = "ID of the owning domain")
    private String domainId;

    @SerializedName("domain")
    @Param(description = "Name of the owning domain")
    private String domain;

    @SerializedName("zoneid")
    @Param(description = "ID of the zone")
    private String zoneId;

    @SerializedName("flavor")
    @Param(description = "Backend flavour: samba or windows")
    private String flavor;

    @SerializedName("hostname")
    @Param(description = "NetBIOS name")
    private String hostname;

    @SerializedName("fqdn")
    @Param(description = "Fully qualified name, once the server has joined a directory")
    private String fqdn;

    @SerializedName("ipmode")
    @Param(description = "dhcp (the address comes from CloudStack) or static (configured on the server, L2 networks)")
    private String ipMode;

    @SerializedName("ipaddress")
    @Param(description = "Static address, when ipmode is static")
    private String ipAddress;

    @SerializedName("netmask")
    @Param(description = "Netmask, when ipmode is static")
    private String netmask;

    @SerializedName("gateway")
    @Param(description = "Gateway, when ipmode is static")
    private String gateway;

    @SerializedName("dnsservers")
    @Param(description = "DNS servers (the customer's domain controllers), comma separated")
    private String dnsServers;

    @SerializedName("allowedcidrs")
    @Param(description = "Networks that may reach TCP 445, comma separated")
    private String allowedCidrs;

    @SerializedName("realm")
    @Param(description = "Directory DNS domain, once joined")
    private String realm;

    @SerializedName("netbiosdomain")
    @Param(description = "Directory NetBIOS domain, once joined")
    private String netbiosDomain;

    @SerializedName("ou")
    @Param(description = "Organisational unit of the computer object")
    private String ou;

    @SerializedName("directorystate")
    @Param(description = "not_joined, joining, joined, degraded, unreachable or failed")
    private String directoryState;

    @SerializedName("health")
    @Param(description = "unknown, ok, degraded or down")
    private String health;

    @SerializedName("agentversion")
    @Param(description = "Version of the agent in the gateway")
    private String agentVersion;

    @SerializedName("capacitybytes")
    @Param(description = "Capacity of the data disk file system in bytes, as last reported")
    private Long capacityBytes;

    @SerializedName("usedbytes")
    @Param(description = "Used bytes, as last reported")
    private Long usedBytes;

    @SerializedName("lastseen")
    @Param(description = "When the agent last answered")
    private Date lastSeen;

    @SerializedName("created")
    @Param(description = "When the file server was created")
    private Date created;

    public FileServerResponse() {
        setObjectName("fileserver");
    }

    public void setId(String v) {
        this.id = v;
    }

    public void setName(String v) {
        this.name = v;
    }

    public void setDescription(String v) {
        this.description = v;
    }

    public void setState(String v) {
        this.state = v;
    }

    public void setAccount(String v) {
        this.account = v;
    }

    public void setDomainId(String v) {
        this.domainId = v;
    }

    public void setDomain(String v) {
        this.domain = v;
    }

    public void setZoneId(String v) {
        this.zoneId = v;
    }

    public void setFlavor(String v) {
        this.flavor = v;
    }

    public void setHostname(String v) {
        this.hostname = v;
    }

    public void setFqdn(String v) {
        this.fqdn = v;
    }

    public void setIpMode(String v) {
        this.ipMode = v;
    }

    public void setIpAddress(String v) {
        this.ipAddress = v;
    }

    public void setNetmask(String v) {
        this.netmask = v;
    }

    public void setGateway(String v) {
        this.gateway = v;
    }

    public void setDnsServers(String v) {
        this.dnsServers = v;
    }

    public void setAllowedCidrs(String v) {
        this.allowedCidrs = v;
    }

    public void setRealm(String v) {
        this.realm = v;
    }

    public void setNetbiosDomain(String v) {
        this.netbiosDomain = v;
    }

    public void setOu(String v) {
        this.ou = v;
    }

    public void setDirectoryState(String v) {
        this.directoryState = v;
    }

    public void setHealth(String v) {
        this.health = v;
    }

    public void setAgentVersion(String v) {
        this.agentVersion = v;
    }

    public void setCapacityBytes(Long v) {
        this.capacityBytes = v;
    }

    public void setUsedBytes(Long v) {
        this.usedBytes = v;
    }

    public void setLastSeen(Date v) {
        this.lastSeen = v;
    }

    public void setCreated(Date v) {
        this.created = v;
    }
}
