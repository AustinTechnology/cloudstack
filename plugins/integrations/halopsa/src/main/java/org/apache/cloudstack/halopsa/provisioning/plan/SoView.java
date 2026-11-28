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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.halopsa.core.client.HaloJson;

import com.fasterxml.jackson.databind.JsonNode;

/** The parts of a Halo sales order (with lines) that provisioning reads. Field names are Halo's [H section 5]. */
public class SoView {
    /** Halo Lookup 34: 8 Closed, 9 Invoiced. */
    public static final int STATUS_CLOSED = 8;
    public static final int STATUS_INVOICED = 9;
    /** Status table: 13 Closed Order. */
    public static final int OPEN_STATUS_CLOSED = 13;

    public static class Line {
        public long id;
        public Long itemId;
        public String itemName;
        public BigDecimal quantity = BigDecimal.ZERO;
        public String name;
        public String note;
        public boolean doNotInvoice;
    }

    public long id;
    public long clientId;
    public String title;
    public int status;
    public int openStatus;
    public long quotationId;
    public long ticketId;
    public Long changeSeq;
    public Instant lastUpdate;
    public List<Line> lines = new ArrayList<>();

    public static SoView parse(JsonNode n) {
        SoView s = new SoView();
        s.id = n.path("id").asLong();
        s.clientId = n.path("client_id").asLong();
        s.title = HaloJson.text(n, "title");
        s.status = n.path("status").asInt(-1);
        s.openStatus = n.path("open_status").asInt(-1);
        s.quotationId = n.path("quotation_id").asLong(0);
        s.ticketId = n.path("ticket_id").asLong(0);
        s.changeSeq = n.hasNonNull("change_seq") ? n.get("change_seq").asLong() : null;
        s.lastUpdate = HaloJson.parseDate(HaloJson.text(n, "last_update_time"));
        JsonNode ls = n.get("lines");
        if (ls != null && ls.isArray()) {
            for (JsonNode l : ls) {
                Line x = new Line();
                x.id = l.path("id").asLong();
                x.itemId = HaloJson.idOrNull(l, "item_id");
                x.itemName = HaloJson.text(l, "item_name");
                x.quantity = l.hasNonNull("quantity") ? l.get("quantity").decimalValue() : BigDecimal.ZERO;
                x.name = HaloJson.text(l, "name");
                x.note = HaloJson.text(l, "note");
                x.doNotInvoice = l.path("do_not_invoice_line").asBoolean(false);
                s.lines.add(x);
            }
        }
        return s;
    }

    /** Closed or invoiced: nothing more will be provisioned for it. */
    public boolean isClosed() {
        return status == STATUS_CLOSED || status == STATUS_INVOICED || openStatus == OPEN_STATUS_CLOSED;
    }
}
