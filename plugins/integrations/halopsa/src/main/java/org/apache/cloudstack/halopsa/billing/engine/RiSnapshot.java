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
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

/** What the preview needs of one Halo recurring invoice (read with its lines). Halo dates are offsetless UTC; ids of recurring invoices are negative. */
public class RiSnapshot {

    /** One recurring-invoice line. */
    public static class Line {
        private final long id;
        private final long itemId;
        private final String itemName;
        private final BigDecimal qty;
        private final BigDecimal unitPrice;
        private final int decimals;
        private final boolean inactive;
        private JsonNode raw;

        public Line(long id, long itemId, String itemName, BigDecimal qty, BigDecimal unitPrice, int decimals, boolean inactive) {
            this.id = id;
            this.itemId = itemId;
            this.itemName = itemName;
            this.qty = qty;
            this.unitPrice = unitPrice;
            this.decimals = decimals;
            this.inactive = inactive;
        }

        public long getId() {
            return id;
        }

        public long getItemId() {
            return itemId;
        }

        public String getItemName() {
            return itemName;
        }

        public BigDecimal getQty() {
            return qty;
        }

        public BigDecimal getUnitPrice() {
            return unitPrice;
        }

        /** {@code item_quantity_decimal_places}: how many decimals Halo keeps on the quantity. */
        public int getDecimals() {
            return decimals;
        }

        public boolean isInactive() {
            return inactive;
        }

        /** The line as Halo returned it, for fields that are only configured by name (the description field). May be {@code null}. */
        public JsonNode getRaw() {
            return raw;
        }

        /** Text of a named field on the line, or {@code null} when the line was not read from JSON or has no such field. */
        public String text(String field) {
            return raw == null || field == null || !raw.has(field) ? null : raw.path(field).asText();
        }
    }

    private long id;
    private long clientId;
    private boolean disabled;
    private Instant endDate;
    private Instant lastCreated;
    private Instant nextCreation;
    private long mostRecentInvoiceId;
    private Boolean latestInvoiceSent;
    private final List<Line> lines = new ArrayList<>();

    public static RiSnapshot parse(JsonNode n) {
        RiSnapshot r = new RiSnapshot();
        r.id = n.path("id").asLong();
        r.clientId = n.path("client_id").asLong();
        r.disabled = n.path("disabled").asBoolean(false);
        r.endDate = date(n, "enddate");
        r.lastCreated = date(n, "lastcreated");
        r.nextCreation = date(n, "nextcreationdate");
        r.mostRecentInvoiceId = n.path("most_recent_invoice_id").asLong(0);
        for (JsonNode l : n.path("lines")) {
            r.lines.add(parseLine(l));
        }
        return r;
    }

    public static Line parseLine(JsonNode l) {
        Line line = parseLineFields(l);
        line.raw = l;
        return line;
    }

    private static Line parseLineFields(JsonNode l) {
        return new Line(l.path("id").asLong(), l.path("_itemid").asLong(), l.path("item_name").asText(""), l.path("qty_order").decimalValue(),
                l.path("unit_price").decimalValue(), l.path("item_quantity_decimal_places").asInt(0), l.path("isinactive").asBoolean(false));
    }

    private static Instant date(JsonNode n, String f) {
        String s = n.path(f).asText("");
        if (s.isEmpty() || s.startsWith("1899")) {
            return null;
        }
        try {
            return LocalDateTime.parse(s.length() > 19 ? s.substring(0, 19) : s).toInstant(ZoneOffset.UTC);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    public long getId() {
        return id;
    }

    public long getClientId() {
        return clientId;
    }

    public boolean isDisabled() {
        return disabled;
    }

    public Instant getEndDate() {
        return endDate;
    }

    public Instant getLastCreated() {
        return lastCreated;
    }

    public Instant getNextCreation() {
        return nextCreation;
    }

    public long getMostRecentInvoiceId() {
        return mostRecentInvoiceId;
    }

    /** Whether the latest generated invoice is already sent, when the run read it; {@code null} = not checked. */
    public Boolean getLatestInvoiceSent() {
        return latestInvoiceSent;
    }

    public void setLatestInvoiceSent(Boolean v) {
        this.latestInvoiceSent = v;
    }

    public List<Line> getLines() {
        return lines;
    }

    public Line line(long lineId) {
        for (Line l : lines) {
            if (l.id == lineId) {
                return l;
            }
        }
        return null;
    }

    public boolean isLive(Instant now) {
        return !disabled && (endDate == null || endDate.isAfter(now));
    }
}
