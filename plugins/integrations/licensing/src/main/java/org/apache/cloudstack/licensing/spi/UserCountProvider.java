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

import java.time.LocalDate;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;

/** Directory counts for {@code user_count} products. Empty means no count exists (never zero). */
public interface UserCountProvider {
    Optional<UserCount> count(long domainId, String productKey, LocalDate day);

    /** Domains that have a directory source for the product, so the evaluator visits them even without an override. */
    default Set<Long> domainsWithSource(String productKey) {
        return Collections.emptySet();
    }
}
