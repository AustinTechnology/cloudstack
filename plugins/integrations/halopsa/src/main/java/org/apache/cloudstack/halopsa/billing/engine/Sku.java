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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;

/** One row of {@code halo_sku_map}: a CloudStack meter mapped to a Halo catalogue item. */
public class Sku {
    /** PRICED: an external source supplies quantity and unit price (EXTERNAL source only). */
    public enum Model { SUBSCRIPTION, METERED, PRICED }

    public enum Source { VCPU, RAM_GB, VOLUME_GB, SPLA_VCPU, PUBLIC_IP, VPC, BACKUP_GB, VM_SNAPSHOT_GB, VOLUME_SNAPSHOT_GB, BANDWIDTH_GB, VM_COUNT, EXTERNAL }

    public enum Basis { ALLOCATED, RUNNING }

    public enum Rounding { CEIL, ROUND2 }

    private long id;
    private String uuid;
    private String name;
    private long haloItemId;
    private Model model = Model.SUBSCRIPTION;
    private Source source;
    private Basis basis = Basis.ALLOCATED;
    private BigDecimal minPerVm;
    private Rounding rounding = Rounding.CEIL;
    private boolean enabled = true;
    private Instant validFrom = Instant.EPOCH;
    private Instant validTo;
    private Set<String> offeringUuids = new HashSet<>();
    private Set<String> hypervisors = new HashSet<>();
    private boolean excludeSourceNat;
    private String meterKey;

    public long getId() {
        return id;
    }

    public Sku setId(long id) {
        this.id = id;
        return this;
    }

    public String getUuid() {
        return uuid;
    }

    public Sku setUuid(String uuid) {
        this.uuid = uuid;
        return this;
    }

    public String getName() {
        return name;
    }

    public Sku setName(String name) {
        this.name = name;
        return this;
    }

    public long getHaloItemId() {
        return haloItemId;
    }

    public Sku setHaloItemId(long haloItemId) {
        this.haloItemId = haloItemId;
        return this;
    }

    public Model getModel() {
        return model;
    }

    public Sku setModel(Model model) {
        this.model = model;
        return this;
    }

    public Source getSource() {
        return source;
    }

    public Sku setSource(Source source) {
        this.source = source;
        return this;
    }

    public Basis getBasis() {
        return basis;
    }

    public Sku setBasis(Basis basis) {
        this.basis = basis;
        return this;
    }

    public BigDecimal getMinPerVm() {
        return minPerVm;
    }

    public Sku setMinPerVm(BigDecimal minPerVm) {
        this.minPerVm = minPerVm;
        return this;
    }

    public Rounding getRounding() {
        return rounding;
    }

    public Sku setRounding(Rounding rounding) {
        this.rounding = rounding;
        return this;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Sku setEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    public Instant getValidFrom() {
        return validFrom;
    }

    public Sku setValidFrom(Instant validFrom) {
        this.validFrom = validFrom;
        return this;
    }

    public Instant getValidTo() {
        return validTo;
    }

    public Sku setValidTo(Instant validTo) {
        this.validTo = validTo;
        return this;
    }

    /** Disk/offering uuids this SKU is limited to; empty = every offering. */
    public Set<String> getOfferingUuids() {
        return offeringUuids;
    }

    public Sku setOfferingUuids(Set<String> offeringUuids) {
        this.offeringUuids = offeringUuids;
        return this;
    }

    /** Hypervisor types (usage record {@code type}) this SKU is limited to; empty = all. */
    public Set<String> getHypervisors() {
        return hypervisors;
    }

    public Sku setHypervisors(Set<String> hypervisors) {
        this.hypervisors = hypervisors;
        return this;
    }

    public boolean isExcludeSourceNat() {
        return excludeSourceNat;
    }

    public Sku setExcludeSourceNat(boolean excludeSourceNat) {
        this.excludeSourceNat = excludeSourceNat;
        return this;
    }

    /** The external meter of an {@code EXTERNAL/PRICED} SKU (filter {@code {"meter":"voice.calls"}}), else {@code null}. */
    public String getMeterKey() {
        return meterKey;
    }

    public Sku setMeterKey(String meterKey) {
        this.meterKey = meterKey;
        return this;
    }

    /** True for SKUs whose quantity and price come from a {@code BillingMeterSource}, not from CloudStack usage. */
    public boolean isExternal() {
        return source == Source.EXTERNAL;
    }

    /** True when the SKU applies on the GMT usage day {@code day} (the window is evaluated at 00:00 GMT of the day). */
    public boolean appliesOn(LocalDate day) {
        Instant at = day.atStartOfDay().toInstant(ZoneOffset.UTC);
        return enabled && !at.isBefore(validFrom) && (validTo == null || at.isBefore(validTo));
    }
}
