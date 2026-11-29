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

/** An open claim: the plugin may write this Halo recurring-invoice line for this client and SKU (DESIGN P1). */
public class Claim {
    private final long id;
    private final long haloClientId;
    private final long recurringInvoiceId;
    private final long lineId;
    private final long itemId;
    private final long skuMapId;

    public Claim(long id, long haloClientId, long recurringInvoiceId, long lineId, long itemId, long skuMapId) {
        this.id = id;
        this.haloClientId = haloClientId;
        this.recurringInvoiceId = recurringInvoiceId;
        this.lineId = lineId;
        this.itemId = itemId;
        this.skuMapId = skuMapId;
    }

    public long getId() {
        return id;
    }

    public long getHaloClientId() {
        return haloClientId;
    }

    public long getRecurringInvoiceId() {
        return recurringInvoiceId;
    }

    public long getLineId() {
        return lineId;
    }

    public long getItemId() {
        return itemId;
    }

    public long getSkuMapId() {
        return skuMapId;
    }
}
