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
package org.apache.cloudstack.halopsa.provisioning.plan;

import com.fasterxml.jackson.databind.JsonNode;

/** The parts of a Halo quote that decide whether its sales order is approved [H section 5]. */
public class QuoteView {
    public long id;
    public long clientId;
    public long salesOrderId;
    public int approvalState = -1;
    public int status = -1;

    public static QuoteView parse(JsonNode n) {
        QuoteView q = new QuoteView();
        q.id = n.path("id").asLong();
        q.clientId = n.path("client_id").asLong();
        q.salesOrderId = n.path("salesorder_id").asLong(0);
        q.approvalState = n.path("approvalstate").asInt(-1);
        q.status = n.path("status").asInt(-1);
        return q;
    }

    /** The quote must point back at the same sales order and client (sales-order-project-context.md). */
    public boolean linksTo(SoView so) {
        return salesOrderId == so.id && clientId == so.clientId;
    }
}
