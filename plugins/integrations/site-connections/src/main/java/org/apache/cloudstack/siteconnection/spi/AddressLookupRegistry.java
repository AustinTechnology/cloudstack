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

import java.util.List;

/**
 * Where Site Connections registers its address lookups. The bean lives in CloudStack's core Spring context
 * ({@code META-INF/cloudstack/core/spring-site-connections-lookup-context.xml}), so Voice ({@code parent=api}, a sibling module) can inject it
 * whether or not Site Connections is configured; an empty registry means manual LocID entry only.
 */
public interface AddressLookupRegistry {
    /** Adds a lookup; one with the same provider uuid replaces the earlier one. */
    void register(AddressLookup lookup);

    void unregister(String providerUuid);

    List<AddressLookup> lookups();
}
