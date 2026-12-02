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
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.beans.factory.annotation.Autowired;

/**
 * Resolves each lane SPI by type. With no lane bean (a lane not merged yet) a neutral default is used that never throws and never blocks
 * (DESIGN 2.1). A lane's bean replaces the default. Defaults are not Spring beans, so they cannot collide with a lane's.
 */
public class LicensingProviders {
    @Autowired(required = false)
    private List<OsClassProvider> osProviders;
    @Autowired(required = false)
    private List<HostCoreProvider> hostProviders;
    @Autowired(required = false)
    private List<UserCountProvider> userProviders;
    @Autowired(required = false)
    private List<FrozenPeriods> frozenProviders;

    private final OsClassProvider defaultOs = new DefaultOsClassProvider();

    public OsClassProvider os() {
        return osProviders == null || osProviders.isEmpty() ? defaultOs : osProviders.get(0);
    }

    public boolean usingDefaultOs() {
        return osProviders == null || osProviders.isEmpty();
    }

    public boolean usingDefaultHostCores() {
        return hostProviders == null || hostProviders.isEmpty();
    }

    public boolean usingDefaultUserCounts() {
        return userProviders == null || userProviders.isEmpty();
    }

    public Optional<HostCores> hostCores(long hostId, LocalDate day) {
        if (usingDefaultHostCores()) {
            return Optional.empty();
        }
        return hostProviders.get(0).cores(hostId, day);
    }

    public Optional<UserCount> userCount(long domainId, String productKey, LocalDate day) {
        if (usingDefaultUserCounts()) {
            return Optional.empty();
        }
        return userProviders.get(0).count(domainId, productKey, day);
    }

    public Set<Long> domainsWithSource(String productKey) {
        if (usingDefaultUserCounts()) {
            return Collections.emptySet();
        }
        return new TreeSet<>(userProviders.get(0).domainsWithSource(productKey));
    }

    /** The period key that freezes the day according to any registered lane, or null. */
    public String frozenPeriodFor(LocalDate day) {
        if (frozenProviders != null) {
            for (FrozenPeriods f : frozenProviders) {
                String k = f.frozenPeriodFor(day);
                if (k != null) {
                    return k;
                }
            }
        }
        return null;
    }

    public boolean productVersionFrozen(String productKey, int version) {
        if (frozenProviders != null) {
            for (FrozenPeriods f : frozenProviders) {
                if (f.productVersionFrozen(productKey, version)) {
                    return true;
                }
            }
        }
        return false;
    }
}
