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
package org.apache.cloudstack.voice.ordering;

import java.time.Instant;
import java.util.List;

/** A quote or an order (one row, see voice-ordering.sql). */
public class OrderRow {
    public static final String QUOTED = "quoted";
    public static final String SUBMITTED = "submitted";
    public static final String SENT = "sent";
    public static final String COMPLETED = "completed";
    public static final String FAILED = "failed";
    public static final String TIMEDOUT = "timedout";

    public long id;
    public String uuid;
    public long providerId;
    /** geographic, 1300 or 1800. */
    public String kind;
    public long domainId;
    public String suburb;
    public String ipndLocationId;
    public String ipndLocationName;
    public int rangeSize = 1;
    public String priceMonth;
    public String setupFee;
    public Instant quoteExpires;
    public String state = QUOTED;
    /** The numbers OTW allocated, as the portal wrote them (comma separated). */
    public String numbers;
    /** The DID list before the confirm, comma separated: the order's numbers are the ones that appear afterwards. */
    public String beforeNumbers;
    public String routingJson;
    public String jobUuid;
    public String error;
    public Long userId;
    public Instant created;
    public Instant updated;

    /** The persistence of orders; the JDBC implementation is {@link JdbcOrderRepo}. */
    public interface Repo {
        void insert(OrderRow r);

        OrderRow find(String uuid);

        OrderRow findByJob(String jobUuid);

        /** Moves quoted to submitted, once. False when the quote was already used: the guard against a double click or a second admin. */
        boolean claim(String uuid, String jobUuid, String routingJson, String beforeNumbers);

        /** Writes the mutable fields (state, numbers, routing, job, error, updated). */
        void save(OrderRow r);

        List<OrderRow> list(Long domainId, String state);

        /** Numbers of this domain ordered recently and perhaps not yet counted by the numbers sync. */
        long pendingNumbers(long domainId);
    }
}
