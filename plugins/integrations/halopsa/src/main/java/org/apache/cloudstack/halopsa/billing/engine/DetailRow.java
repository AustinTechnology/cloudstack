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

/** One resource, one usage day, one SKU: a row of {@code halo_billing_detail}. */
public class DetailRow {
    private final LocalDate day;
    private final Long mappingId;
    private final Long haloClientId;
    private final String resourceType;
    private final String resourceUuid;
    private final String resourceName;
    private final String domainUuid;
    private final long skuMapId;
    private final BigDecimal quantity;
    private final String excludedReason;

    public DetailRow(LocalDate day, Long mappingId, Long haloClientId, String resourceType, String resourceUuid, String resourceName, String domainUuid, long skuMapId,
            BigDecimal quantity, String excludedReason) {
        this.day = day;
        this.mappingId = mappingId;
        this.haloClientId = haloClientId;
        this.resourceType = resourceType;
        this.resourceUuid = resourceUuid;
        this.resourceName = resourceName;
        this.domainUuid = domainUuid;
        this.skuMapId = skuMapId;
        this.quantity = quantity;
        this.excludedReason = excludedReason;
    }

    public LocalDate getDay() {
        return day;
    }

    public Long getMappingId() {
        return mappingId;
    }

    public Long getHaloClientId() {
        return haloClientId;
    }

    public String getResourceType() {
        return resourceType;
    }

    public String getResourceUuid() {
        return resourceUuid;
    }

    public String getResourceName() {
        return resourceName;
    }

    public String getDomainUuid() {
        return domainUuid;
    }

    public long getSkuMapId() {
        return skuMapId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    /** {@code null} for billed usage; else {@code unmapped}, {@code class:internal}, {@code class:managed-service} or {@code not-billable}. */
    public String getExcludedReason() {
        return excludedReason;
    }
}
