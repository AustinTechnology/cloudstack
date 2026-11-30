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

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** The rate-card categories (DESIGN 6.4, Local dropped by D21) and the pseudo categories a call can get instead. */
public final class Categories {
    public static final String NATIONAL = "national";
    public static final String MOBILE = "mobile";
    public static final String C13 = "13";
    public static final String C1300 = "1300";
    public static final String C1800 = "1800";
    public static final String OPERATOR = "operator";
    public static final String INTERNATIONAL = "international";

    /** Unanswered, or answered with zero seconds: no charge, not counted. */
    public static final String EXCLUDED = "excluded";
    /** Emergency calls are never charged. */
    public static final String EMERGENCY = "emergency";
    /** No rule matched: the call gets {@code rate_error=uncategorised} until an admin adds a rule. */
    public static final String UNCATEGORISED = "uncategorised";

    /** The categories with a rate row on every offering, in display order. */
    public static final Set<String> RATED = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            NATIONAL, MOBILE, C13, C1300, C1800, OPERATOR, INTERNATIONAL)));

    /** Every value a rule may assign. */
    public static final Set<String> RULE_TARGETS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            NATIONAL, MOBILE, C13, C1300, C1800, OPERATOR, INTERNATIONAL, EMERGENCY, EXCLUDED)));

    public static final Set<String> DID_TYPES = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "fnn", "fnn_10", "fnn_100", "13", "1300", "1800", "mobile")));

    private Categories() {
    }
}
