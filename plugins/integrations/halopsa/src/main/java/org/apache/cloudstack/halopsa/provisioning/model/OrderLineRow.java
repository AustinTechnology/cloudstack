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

import java.math.BigDecimal;

/** A {@code halo_order_line} row. */
public class OrderLineRow {
    public static final String MAPPED = "mapped";
    public static final String BILLING_ONLY = "billing_only";
    public static final String UNMAPPED = "unmapped";
    public static final String NEEDS_INPUT = "needs_input";

    public long id;
    public long orderId;
    public long haloLineId;
    public Long haloItemId;
    public String itemName;
    public BigDecimal quantity = BigDecimal.ZERO;
    public String description;
    public Long catalogId;
    public String paramsJson;
    public String state = UNMAPPED;
}
