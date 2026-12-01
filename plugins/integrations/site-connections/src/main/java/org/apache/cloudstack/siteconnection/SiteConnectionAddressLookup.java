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
package org.apache.cloudstack.siteconnection;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.siteconnection.carbon.CarbonDriver;
import org.apache.cloudstack.siteconnection.spi.AddressCandidate;
import org.apache.cloudstack.siteconnection.spi.AddressLookup;
import org.apache.cloudstack.siteconnection.spi.AddressLookupBusyException;
import org.apache.commons.lang3.StringUtils;

/**
 * The Carbon address search of one Site Connections provider, registered in the core-context {@code AddressLookupRegistry} (Voice DESIGN
 * 21.3a). Every search goes through {@link CarbonDriver#searchAddresses}, so it uses the provider's stored credentials, its cached session (no
 * extra login against Carbon's login rate limit) and the shared per-minute budget.
 */
public class SiteConnectionAddressLookup implements AddressLookup {
    private final SiteConnectionManagerImpl mgr;
    private final long providerId;
    private final String uuid;
    private final String name;

    SiteConnectionAddressLookup(SiteConnectionManagerImpl mgr, SiteConnectionProviderVO p) {
        this.mgr = mgr;
        this.providerId = p.getId();
        this.uuid = p.getUuid();
        this.name = p.getName();
    }

    @Override
    public String providerUuid() {
        return uuid;
    }

    @Override
    public String providerName() {
        return name;
    }

    private SiteConnectionProviderVO provider() {
        SiteConnectionProviderVO p = mgr.providerById(providerId);
        return p != null && p.isEnabled() && CarbonDriver.TYPE.equals(p.getProviderType()) ? p : null;
    }

    @Override
    public boolean providerReady() {
        return provider() != null;
    }

    @Override
    public List<AddressCandidate> search(String query) {
        SiteConnectionProviderVO p = provider();
        if (p == null) {
            throw new IllegalStateException("Site connection provider " + name + " is disabled or removed");
        }
        if (!mgr.tryCarrierCall(providerId, true)) {
            throw new AddressLookupBusyException(mgr.secondsUntilLookup(providerId));
        }
        return ((CarbonDriver) mgr.driverFor(p)).searchAddresses(p, query);
    }

    @Override
    public List<AddressCandidate> knownLocations(long domainId) {
        List<AddressCandidate> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (SiteConnectionVO c : mgr.connectionsOf(providerId)) {
            if (c.getDomainId() == null || c.getDomainId() != domainId || StringUtils.isBlank(c.getLocationId()) || !seen.add(c.getLocationId())) {
                continue;
            }
            out.add(new AddressCandidate(c.getLocationId(), c.getAddress(), AddressCandidate.SOURCE_SITE_CONNECTION));
        }
        return out;
    }
}
