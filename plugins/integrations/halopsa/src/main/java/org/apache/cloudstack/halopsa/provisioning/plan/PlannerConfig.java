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
import java.util.HashMap;
import java.util.Map;

/** Settings and context the planner reads; built by the engine from the ConfigKeys. */
public class PlannerConfig {
    /** Halo catalogue item id to component kind: {@code vcpu}, {@code ramgb}, {@code ssdgb}, {@code splavcpu}, {@code ipv4} (Q4 defaults 565 to 569). */
    public Map<Long, String> componentItems = new HashMap<>();
    /** The largest number of VMs one line may ask for. */
    public int maxPerLine = 20;
    /** Parent domain for a created client domain; {@code null} means ROOT. */
    public Long defaultParentDomainId;
    /** {@code -1}: leave CloudStack's default limits; {@code n >= 0}: set the new account's limits to the plan totals plus n percent. */
    public int limitsHeadroomPercent = -1;
    /** Halo item id to the client's current billed quantity, for the billing impact preview. */
    public Map<Long, BigDecimal> currentQuantities = new HashMap<>();
    /** Whether Halo's order status is written back (adds the two so_status steps). */
    public boolean soStatusWriteback;
}
