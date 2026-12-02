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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** What an external source proposes for one Halo client and one {@code EXTERNAL} SKU (quantity, price and description for PRICED; quantity only otherwise), or the reasons it is blocked. */
public final class ExternalQty {
    private final long haloClientId;
    private final String haloClientName;
    private final Sku sku;
    private final String sourceKey;
    private final String snapshotKey;
    private final Set<Long> domainIds;
    private final BigDecimal qty;
    private final BigDecimal unitPrice;
    private final String description;
    private final List<String> blockedReasons;

    private ExternalQty(long client, String name, Sku sku, String sourceKey, String snapshotKey, Set<Long> domainIds, BigDecimal qty, BigDecimal unitPrice, String description,
            List<String> blocked) {
        this.haloClientId = client;
        this.haloClientName = name;
        this.sku = sku;
        this.sourceKey = sourceKey;
        this.snapshotKey = snapshotKey;
        this.domainIds = Collections.unmodifiableSet(new TreeSet<>(domainIds));
        this.qty = qty;
        this.unitPrice = unitPrice;
        this.description = description;
        this.blockedReasons = Collections.unmodifiableList(new ArrayList<>(blocked));
    }

    public static ExternalQty ready(long client, String name, Sku sku, String sourceKey, String snapshotKey, Set<Long> domainIds, BigDecimal qty, BigDecimal unitPrice, String description) {
        return new ExternalQty(client, name, sku, sourceKey, snapshotKey, domainIds, qty, unitPrice, description, Collections.<String>emptyList());
    }

    /** A proposal of a QUANTITY meter: quantity only, the price and description stay Halo's. */
    public static ExternalQty readyQuantity(long client, String name, Sku sku, String sourceKey, String snapshotKey, Set<Long> domainIds, BigDecimal qty) {
        return new ExternalQty(client, name, sku, sourceKey, snapshotKey, domainIds, qty, null, null, Collections.<String>emptyList());
    }

    public static ExternalQty blocked(long client, String name, Sku sku, String sourceKey, String snapshotKey, Set<Long> domainIds, List<String> reasons) {
        return new ExternalQty(client, name, sku, sourceKey, snapshotKey, domainIds, null, null, null, reasons);
    }

    /** True for a proposal of a QUANTITY meter (an {@code EXTERNAL/SUBSCRIPTION} SKU): the price is never set. */
    public boolean isQuantityOnly() {
        return sku.getModel() != Sku.Model.PRICED;
    }

    public boolean isBlocked() {
        return !blockedReasons.isEmpty();
    }

    public long getHaloClientId() {
        return haloClientId;
    }

    public String getHaloClientName() {
        return haloClientName;
    }

    public Sku getSku() {
        return sku;
    }

    public String getSourceKey() {
        return sourceKey;
    }

    public String getSnapshotKey() {
        return snapshotKey;
    }

    public Set<Long> getDomainIds() {
        return domainIds;
    }

    public BigDecimal getQty() {
        return qty;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public String getDescription() {
        return description;
    }

    public List<String> getBlockedReasons() {
        return blockedReasons;
    }
}
