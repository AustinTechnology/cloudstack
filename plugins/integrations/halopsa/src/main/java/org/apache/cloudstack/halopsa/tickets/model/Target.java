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
package org.apache.cloudstack.halopsa.tickets.model;

/** Where a signal's ticket goes: a Halo client (and site) and whether a customer may see it, or nobody when {@code clientId} is null. */
public class Target {
    private final Long clientId;
    private final Long siteId;
    private final boolean customerAllowed;
    private final String reason;

    public Target(Long clientId, Long siteId, boolean customerAllowed, String reason) {
        this.clientId = clientId;
        this.siteId = siteId;
        this.customerAllowed = customerAllowed;
        this.reason = reason;
    }

    public static Target none(String reason) {
        return new Target(null, null, false, reason);
    }

    public Long getClientId() {
        return clientId;
    }

    public Long getSiteId() {
        return siteId;
    }

    /** Only a {@code customer} class mapping may ever be shown to the customer; managed-service and internal never. */
    public boolean isCustomerAllowed() {
        return customerAllowed;
    }

    public String getReason() {
        return reason;
    }

    public boolean isResolved() {
        return clientId != null;
    }
}
