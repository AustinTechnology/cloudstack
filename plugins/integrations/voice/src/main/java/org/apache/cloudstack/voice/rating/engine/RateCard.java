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
package org.apache.cloudstack.voice.rating.engine;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** An offering as the engine sees it: plan, covered categories and one {@link RateRow} per category. */
public final class RateCard {
    public static final String PAYG = "payg";
    public static final String UNLIMITED = "unlimited";
    public static final String ALLOWANCE = "allowance";

    public final long id;
    public final String name;
    public final String planType;
    public final Set<String> planCategories;
    public final Integer allowanceMinutes;
    public final Map<String, RateRow> rates;

    public RateCard(long id, String name, String planType, Set<String> planCategories, Integer allowanceMinutes, Map<String, RateRow> rates) {
        this.id = id;
        this.name = name;
        this.planType = planType;
        this.planCategories = Collections.unmodifiableSet(new LinkedHashSet<>(planCategories));
        this.allowanceMinutes = allowanceMinutes;
        this.rates = rates;
    }
}
