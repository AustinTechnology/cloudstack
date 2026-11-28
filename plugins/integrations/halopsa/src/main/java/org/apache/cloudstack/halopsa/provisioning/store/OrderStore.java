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
package org.apache.cloudstack.halopsa.provisioning.store;

import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.provisioning.model.CatalogItem;
import org.apache.cloudstack.halopsa.provisioning.model.DeployJob;
import org.apache.cloudstack.halopsa.provisioning.model.OrderLineRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderRow;
import org.apache.cloudstack.halopsa.provisioning.model.OrderState;

/** Persistence of the catalogue map, orders, their lines and deploy jobs. The state machine only talks to this interface; the JDBC implementation owns the SQL. */
public interface OrderStore {

    // ---- catalogue
    List<CatalogItem> catalog();

    CatalogItem catalogByUuid(String uuid);

    CatalogItem saveCatalog(CatalogItem item);

    boolean deleteCatalog(long id);

    /** True when an order line uses the catalogue row (so it cannot be deleted, only disabled). */
    boolean catalogInUse(long id);

    // ---- orders
    OrderRow findBySo(long soId);

    OrderRow findByUuid(String uuid);

    OrderRow findById(long id);

    List<OrderRow> all();

    List<OrderRow> inStates(OrderState... states);

    /** Inserts the order and returns it with its id and uuid. */
    OrderRow create(OrderRow o);

    /** Updates the planning columns (plan, needs input, quote, client, change sequence, mapping, note, revision) while the state is still {@code expected}; false when it moved. */
    boolean savePlan(OrderRow o, OrderState expected);

    /** Compare-and-set of the state; {@code failureReason} is stored when not null. */
    boolean transition(long orderId, OrderState from, OrderState to, String note, String failureReason);

    void saveApproval(long orderId, Long userId, boolean approved);

    void saveTicket(long orderId, Long linkId, Long haloTicketId);

    void saveChangeSeq(long orderId, Long changeSeq, java.time.Instant lastUpdate);

    void saveOverrides(long orderId, String overridesJson);

    Map<String, Long> countByState();

    // ---- lines and jobs
    List<OrderLineRow> lines(long orderId);

    void replaceLines(long orderId, List<OrderLineRow> lines);

    List<DeployJob> jobs(long orderId);

    DeployJob jobByUuid(String uuid);

    /** Adds the jobs whose natural key is not there yet. */
    void insertJobs(long orderId, List<DeployJob> jobs);

    void saveJob(DeployJob j);
}
