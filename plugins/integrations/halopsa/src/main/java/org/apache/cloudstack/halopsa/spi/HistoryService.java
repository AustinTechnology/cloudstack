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

/** Per-object History (the "History" tab of every Halo-backed object). Every state change, outbox result and sync-detected change writes one row. */
public interface HistoryService {
    /**
     * @param resource     the object the row is shown under ({@code VirtualMachine}, {@code Domain}, {@code Mapping}, {@code BillingRun}, {@code Order}, {@code Ticket}, ...)
     * @param eventType    short label such as {@code Asset}, {@code Mapping}, {@code Billing}
     * @param outboxId     the {@code halo_outbox} row id, or {@code null}
     */
    void record(ResourceRef resource, Feature feature, String eventType, String description, Long userId, Long outboxId);

    /** Same, for objects that are not a plain CloudStack resource: the key is just a type and a uuid or id string. */
    void record(String resourceType, String resourceKey, Feature feature, String eventType, String description, Long userId, Long outboxId);
}
