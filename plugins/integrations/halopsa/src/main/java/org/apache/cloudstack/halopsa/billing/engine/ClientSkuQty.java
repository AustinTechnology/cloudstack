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
import java.time.LocalDate;
import java.util.Set;

/** A client's result for one SKU over the period, before it is matched to Halo lines. */
public class ClientSkuQty {
    private final long haloClientId;
    private final String haloClientName;
    private final Sku sku;
    private final BigDecimal lastDayQty;
    private final BigDecimal averageQty;
    private final BigDecimal rawQty;
    private final BigDecimal proposedQty;
    private final Set<Long> pinnedInvoices;

    public ClientSkuQty(long haloClientId, String haloClientName, Sku sku, BigDecimal lastDayQty, BigDecimal averageQty, Set<Long> pinnedInvoices) {
        this.haloClientId = haloClientId;
        this.haloClientName = haloClientName;
        this.sku = sku;
        this.lastDayQty = lastDayQty;
        this.averageQty = averageQty;
        this.pinnedInvoices = pinnedInvoices;
        this.rawQty = sku.getModel() == Sku.Model.METERED ? averageQty : lastDayQty;
        this.proposedQty = Meters.round(sku, rawQty);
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

    /** Quantity on the last usage day of the period (the subscription basis). */
    public BigDecimal getLastDayQty() {
        return lastDayQty;
    }

    /** Sum of the daily quantities divided by the days in the period (the metered basis, and the adjustment basis). */
    public BigDecimal getAverageQty() {
        return averageQty;
    }

    public BigDecimal getRawQty() {
        return rawQty;
    }

    public BigDecimal getProposedQty() {
        return proposedQty;
    }

    /** Halo recurring invoices pinned by the client's mapping rows on the last usage day; empty = no pin. */
    public Set<Long> getPinnedInvoices() {
        return pinnedInvoices;
    }

    public String basisNote(LocalDate lastDay) {
        return sku.getModel() == Sku.Model.METERED ? "average over the period " + averageQty.setScale(4, java.math.RoundingMode.HALF_UP)
                : "quantity on " + lastDay + " " + lastDayQty.setScale(4, java.math.RoundingMode.HALF_UP);
    }
}
