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

/** A row of {@code halo_billing_line} before it is stored. */
public class PlannedLine {
    public enum Kind { QUANTITY, METERED, PRICED, ADJUSTMENT, CORRECTION }

    public enum State {
        PLANNED, NO_CHANGE, CONFLICT, UNCLAIMED, MISSING_LINE, EXCLUDED, LATE, DRY_RUN, APPLIED, REJECTED, UNKNOWN, MANUAL, BLOCKED;

        public String db() {
            return name().toLowerCase();
        }

        /** States the apply step still has to work on. Everything else is final for the run. */
        public boolean isOpen() {
            return this == PLANNED || this == DRY_RUN || this == UNKNOWN;
        }
    }

    private long haloClientId;
    private String haloClientName;
    private Long claimId;
    private Long recurringInvoiceId;
    private Long lineId;
    private long itemId;
    private long skuMapId;
    private Kind kind;
    private BigDecimal rawQty;
    private BigDecimal haloQty;
    private BigDecimal lastWrittenQty;
    private BigDecimal proposedQty;
    private BigDecimal unitPrice;
    private Integer itemDecimals;
    private Instant riNextCreation;
    private State state;
    private Long correctionOfLineId;
    private String note;
    // PRICED lines only: what the source proposed, what the plugin last wrote, and the snapshot to freeze after a live apply
    private BigDecimal proposedPrice;
    private BigDecimal lastWrittenPrice;
    private String description;
    private String sourceKey;
    private String snapshotKey;
    private java.util.Set<Long> domainIds = new java.util.TreeSet<>();

    public long getHaloClientId() {
        return haloClientId;
    }

    public PlannedLine setHaloClientId(long v) {
        this.haloClientId = v;
        return this;
    }

    public String getHaloClientName() {
        return haloClientName;
    }

    public PlannedLine setHaloClientName(String v) {
        this.haloClientName = v;
        return this;
    }

    public Long getClaimId() {
        return claimId;
    }

    public PlannedLine setClaimId(Long v) {
        this.claimId = v;
        return this;
    }

    public Long getRecurringInvoiceId() {
        return recurringInvoiceId;
    }

    public PlannedLine setRecurringInvoiceId(Long v) {
        this.recurringInvoiceId = v;
        return this;
    }

    public Long getLineId() {
        return lineId;
    }

    public PlannedLine setLineId(Long v) {
        this.lineId = v;
        return this;
    }

    public long getItemId() {
        return itemId;
    }

    public PlannedLine setItemId(long v) {
        this.itemId = v;
        return this;
    }

    public long getSkuMapId() {
        return skuMapId;
    }

    public PlannedLine setSkuMapId(long v) {
        this.skuMapId = v;
        return this;
    }

    public Kind getKind() {
        return kind;
    }

    public PlannedLine setKind(Kind v) {
        this.kind = v;
        return this;
    }

    public BigDecimal getRawQty() {
        return rawQty;
    }

    public PlannedLine setRawQty(BigDecimal v) {
        this.rawQty = v;
        return this;
    }

    public BigDecimal getHaloQty() {
        return haloQty;
    }

    public PlannedLine setHaloQty(BigDecimal v) {
        this.haloQty = v;
        return this;
    }

    public BigDecimal getLastWrittenQty() {
        return lastWrittenQty;
    }

    public PlannedLine setLastWrittenQty(BigDecimal v) {
        this.lastWrittenQty = v;
        return this;
    }

    public BigDecimal getProposedQty() {
        return proposedQty;
    }

    public PlannedLine setProposedQty(BigDecimal v) {
        this.proposedQty = v;
        return this;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public PlannedLine setUnitPrice(BigDecimal v) {
        this.unitPrice = v;
        return this;
    }

    public Integer getItemDecimals() {
        return itemDecimals;
    }

    public PlannedLine setItemDecimals(Integer v) {
        this.itemDecimals = v;
        return this;
    }

    public Instant getRiNextCreation() {
        return riNextCreation;
    }

    public PlannedLine setRiNextCreation(Instant v) {
        this.riNextCreation = v;
        return this;
    }

    public State getState() {
        return state;
    }

    public PlannedLine setState(State v) {
        this.state = v;
        return this;
    }

    public Long getCorrectionOfLineId() {
        return correctionOfLineId;
    }

    public PlannedLine setCorrectionOfLineId(Long v) {
        this.correctionOfLineId = v;
        return this;
    }

    public String getNote() {
        return note;
    }

    public PlannedLine setNote(String v) {
        this.note = v;
        return this;
    }

    public BigDecimal getProposedPrice() {
        return proposedPrice;
    }

    public PlannedLine setProposedPrice(BigDecimal v) {
        this.proposedPrice = v;
        return this;
    }

    public BigDecimal getLastWrittenPrice() {
        return lastWrittenPrice;
    }

    public PlannedLine setLastWrittenPrice(BigDecimal v) {
        this.lastWrittenPrice = v;
        return this;
    }

    public String getDescription() {
        return description;
    }

    public PlannedLine setDescription(String v) {
        this.description = v;
        return this;
    }

    public String getSourceKey() {
        return sourceKey;
    }

    public PlannedLine setSourceKey(String v) {
        this.sourceKey = v;
        return this;
    }

    public String getSnapshotKey() {
        return snapshotKey;
    }

    public PlannedLine setSnapshotKey(String v) {
        this.snapshotKey = v;
        return this;
    }

    public java.util.Set<Long> getDomainIds() {
        return domainIds;
    }

    public PlannedLine setDomainIds(java.util.Set<Long> v) {
        this.domainIds = v;
        return this;
    }

    /** Estimated value of the proposed quantity at the price seen on the line (display only: Halo owns prices, P2). */
    public BigDecimal estimatedValue() {
        if (kind == Kind.PRICED) {
            return proposedQty == null || proposedPrice == null ? null : proposedQty.multiply(proposedPrice).setScale(2, java.math.RoundingMode.HALF_UP);
        }
        return proposedQty == null || unitPrice == null ? null : proposedQty.multiply(unitPrice).setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
