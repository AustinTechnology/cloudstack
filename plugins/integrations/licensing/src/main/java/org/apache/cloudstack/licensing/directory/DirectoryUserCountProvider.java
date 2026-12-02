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
package org.apache.cloudstack.licensing.directory;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.licensing.spi.UserCount;
import org.apache.cloudstack.licensing.spi.UserCountProvider;

/**
 * The directory lane's {@link UserCountProvider} (DESIGN 3.2, 6.4). A day's count is the latest successful read on or before it: a read on the day itself
 * is current, an earlier one is carried forward and flagged {@code stale}. A domain that never had a successful read has no count (never zero).
 */
public class DirectoryUserCountProvider implements UserCountProvider {
    @Inject
    private DirectoryStore store;

    @Override
    public Optional<UserCount> count(long domainId, String productKey, LocalDate day) {
        return store.countForDay(domainId, productKey, day).map(r -> new UserCount(r.sourceId, r.count, r.day.isBefore(day)));
    }

    @Override
    public Set<Long> domainsWithSource(String productKey) {
        return store.domainsWithSource(productKey);
    }
}
