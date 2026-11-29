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
package org.apache.cloudstack.halopsa.billing.engine;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * One {@code cloud_usage} row in the form the engine needs: ids already translated to uuids. A row is one resource for one GMT usage day
 * (a resource can have several rows on a day, for example when its offering changed).
 */
public class UsageRow {
    public static final int RUNNING_VM = 1;
    public static final int ALLOCATED_VM = 2;
    public static final int IP_ADDRESS = 3;
    public static final int NETWORK_BYTES_SENT = 4;
    public static final int NETWORK_BYTES_RECEIVED = 5;
    public static final int VOLUME = 6;
    public static final int SNAPSHOT = 9;
    public static final int VM_SNAPSHOT = 25;
    public static final int VM_SNAPSHOT_ON_PRIMARY = 27;
    public static final int BACKUP = 28;
    public static final int VPC = 31;

    private int usageType;
    private Instant start;
    private double hours;
    private Long cpu;
    private Long memoryMb;
    private Long sizeBytes;
    private String vmUuid;
    private String resourceType;
    private String resourceUuid;
    private String resourceName;
    private Long domainId;
    private String domainUuid;
    private long accountId;
    private String projectUuid;
    private String offeringUuid;
    private String hypervisor;
    private boolean system;
    private boolean sourceNat;
    private Boolean windows;
    private Boolean splaOverride;
    private boolean vmIdUnreliable;

    /** The GMT usage day the row belongs to: the UTC date of its start, never the AWST date (P5). */
    public LocalDate day() {
        return start.atOffset(ZoneOffset.UTC).toLocalDate();
    }

    public int getUsageType() {
        return usageType;
    }

    public UsageRow setUsageType(int usageType) {
        this.usageType = usageType;
        return this;
    }

    public Instant getStart() {
        return start;
    }

    public UsageRow setStart(Instant start) {
        this.start = start;
        return this;
    }

    /** {@code raw_usage}: hours for most types, bytes for the network types. */
    public double getHours() {
        return hours;
    }

    public UsageRow setHours(double hours) {
        this.hours = hours;
        return this;
    }

    public Long getCpu() {
        return cpu;
    }

    public UsageRow setCpu(Long cpu) {
        this.cpu = cpu;
        return this;
    }

    public Long getMemoryMb() {
        return memoryMb;
    }

    public UsageRow setMemoryMb(Long memoryMb) {
        this.memoryMb = memoryMb;
        return this;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public UsageRow setSizeBytes(Long sizeBytes) {
        this.sizeBytes = sizeBytes;
        return this;
    }

    /** The virtual machine the row belongs to (volumes, backups, snapshots, VM usage), or {@code null}. */
    public String getVmUuid() {
        return vmUuid;
    }

    public UsageRow setVmUuid(String vmUuid) {
        this.vmUuid = vmUuid;
        return this;
    }

    /** Mapping resource type used for resolution: {@code VirtualMachine} when {@link #getVmUuid()} is set, else the row's own kind. */
    public String getResourceType() {
        return resourceType;
    }

    public UsageRow setResourceType(String resourceType) {
        this.resourceType = resourceType;
        return this;
    }

    public String getResourceUuid() {
        return resourceUuid;
    }

    public UsageRow setResourceUuid(String resourceUuid) {
        this.resourceUuid = resourceUuid;
        return this;
    }

    public String getResourceName() {
        return resourceName;
    }

    public UsageRow setResourceName(String resourceName) {
        this.resourceName = resourceName;
        return this;
    }

    public Long getDomainId() {
        return domainId;
    }

    public UsageRow setDomainId(Long domainId) {
        this.domainId = domainId;
        return this;
    }

    public String getDomainUuid() {
        return domainUuid;
    }

    public UsageRow setDomainUuid(String domainUuid) {
        this.domainUuid = domainUuid;
        return this;
    }

    public long getAccountId() {
        return accountId;
    }

    public UsageRow setAccountId(long accountId) {
        this.accountId = accountId;
        return this;
    }

    public String getProjectUuid() {
        return projectUuid;
    }

    public UsageRow setProjectUuid(String projectUuid) {
        this.projectUuid = projectUuid;
        return this;
    }

    public String getOfferingUuid() {
        return offeringUuid;
    }

    public UsageRow setOfferingUuid(String offeringUuid) {
        this.offeringUuid = offeringUuid;
        return this;
    }

    public String getHypervisor() {
        return hypervisor;
    }

    public UsageRow setHypervisor(String hypervisor) {
        this.hypervisor = hypervisor;
        return this;
    }

    public boolean isSystem() {
        return system;
    }

    public UsageRow setSystem(boolean system) {
        this.system = system;
        return this;
    }

    public boolean isSourceNat() {
        return sourceNat;
    }

    public UsageRow setSourceNat(boolean sourceNat) {
        this.sourceNat = sourceNat;
        return this;
    }

    /** Guest OS is Windows (template/VM guest OS category), or {@code null} when unknown. */
    public Boolean getWindows() {
        return windows;
    }

    public UsageRow setWindows(Boolean windows) {
        this.windows = windows;
        return this;
    }

    /** VM detail {@code halo.billing.spla} (true/false), or {@code null}. */
    public Boolean getSplaOverride() {
        return splaOverride;
    }

    public UsageRow setSplaOverride(Boolean splaOverride) {
        this.splaOverride = splaOverride;
        return this;
    }

    /**
     * The row's virtual machine id points at a system VM (console proxy, router...) although the row is a user VM's usage: the usage record of some
     * External VMs carries the wrong instance id. The VM uuid is then not usable as a resource key and only the domain attributes the row.
     */
    public boolean isVmIdUnreliable() {
        return vmIdUnreliable;
    }

    public UsageRow setVmIdUnreliable(boolean v) {
        this.vmIdUnreliable = v;
        return this;
    }

    /** SPLA applies when the per-VM override says so, else when the guest OS is Windows. */
    public boolean isSpla() {
        return splaOverride != null ? splaOverride : Boolean.TRUE.equals(windows);
    }
}
