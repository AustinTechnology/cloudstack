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
package org.apache.cloudstack.licensing.spi;

/**
 * Periods that are final (a finalised report, an applied bill snapshot). Report and billing lanes each register a bean; core asks all of them.
 * A frozen day is never re-evaluated, no assignment may start, end or change on it, and a product version used in it cannot be edited.
 */
public interface FrozenPeriods {
    /** The period key (for example {@code halo:2026-12}) that freezes the GMT day {@code yyyy-MM-dd}, or null when the day is open. */
    String frozenPeriodFor(java.time.LocalDate day);

    /** True when a final report or applied bill used this product version. */
    default boolean productVersionFrozen(String productKey, int version) {
        return false;
    }
}
