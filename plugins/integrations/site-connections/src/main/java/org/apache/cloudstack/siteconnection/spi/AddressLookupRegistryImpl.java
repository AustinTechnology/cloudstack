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
package org.apache.cloudstack.siteconnection.spi;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory registry, one entry per provider uuid. */
public class AddressLookupRegistryImpl implements AddressLookupRegistry {
    private final Map<String, AddressLookup> lookups = new ConcurrentHashMap<>();

    @Override
    public void register(AddressLookup lookup) {
        lookups.put(lookup.providerUuid(), lookup);
    }

    @Override
    public void unregister(String providerUuid) {
        lookups.remove(providerUuid);
    }

    @Override
    public List<AddressLookup> lookups() {
        return new ArrayList<>(lookups.values());
    }
}
