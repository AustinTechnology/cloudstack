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
package org.apache.cloudstack.halopsa.provisioning.model;

import java.time.Instant;

/** A {@code halo_order} row: one Halo sales order tracked for provisioning. */
public class OrderRow {
    public long id;
    public String uuid;
    public long soId;
    public Long quoteId;
    public long clientId;
    public Long changeSeq;
    public Instant lastUpdate;
    public Long mappingId;
    public OrderState state = OrderState.DETECTED;
    public String statusNote;
    public String planJson;
    public int planRevision;
    public String needsInputJson;
    public String overridesJson;
    public Long approvedBy;
    public boolean approved;
    public Instant approvedAt;
    public Long ticketLinkId;
    public Long haloTicketId;
    public String failureReason;
    public Instant created;
    public Instant updated;
}
