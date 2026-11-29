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
package org.apache.cloudstack.halopsa.spi;

/** The answer of {@link CustomerMappingService#resolve}: which Halo client owns a resource at a given instant, and with what effect. */
public class Resolution {
    private final MappingRow row;

    public Resolution(MappingRow row) {
        this.row = row;
    }

    public long getMappingId() {
        return row.getId();
    }

    public long getHaloClientId() {
        return row.getHaloClientId();
    }

    public ServiceClass getServiceClass() {
        return row.getServiceClass();
    }

    public boolean isBillable() {
        return row.isBillable();
    }

    public Long getHaloSiteId() {
        return row.getHaloSiteId();
    }

    /** The pinned Halo recurring invoice, or {@code null}. */
    public Long getHaloRecurringInvoiceId() {
        return row.getHaloRecurringInvoiceId();
    }

    public MappingRow getRow() {
        return row;
    }
}
