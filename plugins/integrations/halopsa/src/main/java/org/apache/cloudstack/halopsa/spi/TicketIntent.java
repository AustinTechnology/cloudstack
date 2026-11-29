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

/** A request to open (or correlate with) a Halo ticket. */
public class TicketIntent {
    private final String dedupeKey;
    private final long haloClientId;
    private final String summary;
    private final String details;
    private final boolean customerVisible;
    private final String originTag;

    public TicketIntent(String dedupeKey, long haloClientId, String summary, String details, boolean customerVisible, String originTag) {
        this.dedupeKey = dedupeKey;
        this.haloClientId = haloClientId;
        this.summary = summary;
        this.details = details;
        this.customerVisible = customerVisible;
        this.originTag = originTag;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }

    public long getHaloClientId() {
        return haloClientId;
    }

    public String getSummary() {
        return summary;
    }

    public String getDetails() {
        return details;
    }

    public boolean isCustomerVisible() {
        return customerVisible;
    }

    /** {@code order}, {@code plugin}, ... as stored in {@code halo_ticket_link.origin}. */
    public String getOriginTag() {
        return originTag;
    }
}
