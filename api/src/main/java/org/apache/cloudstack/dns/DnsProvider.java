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

package org.apache.cloudstack.dns;

import java.util.List;

import org.apache.cloudstack.dns.exception.DnsProviderException;

import com.cloud.utils.component.Adapter;

public interface DnsProvider extends Adapter {
    DnsProviderType getProviderType();

    /**
     * Whether a server of this provider may be registered for one customer account under the
     * customer scope contract (an owning account and domain plus provider-reviewed zone scope).
     * Denied unless a provider explicitly opts in, so a provider whose credentials can reach
     * other tenants is never customer-scoped by inference.
     * <p>
     * A provider that opts in must itself confine every zone and record operation to the zone IDs the
     * manager stores as {@code zone.<id>} server details; the capability only admits the registration.
     */
    default boolean supportsCustomerScope() {
        return false;
    }

    // Validates connectivity to the server
    void validate(DnsServer server) throws Exception;

    String validateAndResolveServer(DnsServer server) throws Exception;

    // Zone Operations
    String provisionZone(DnsServer server, DnsZone zone) throws DnsProviderException;
    void deleteZone(DnsServer server, DnsZone zone) throws DnsProviderException;
    void updateZone(DnsServer server, DnsZone zone) throws DnsProviderException;

    String addRecord(DnsServer server, DnsZone zone, DnsRecord record) throws DnsProviderException;
    List<DnsRecord> listRecords(DnsServer server, DnsZone zone) throws DnsProviderException;
    String updateRecord(DnsServer server, DnsZone zone, DnsRecord record) throws DnsProviderException;
    String deleteRecord(DnsServer server, DnsZone zone, DnsRecord record) throws DnsProviderException;
    boolean dnsRecordExists(DnsServer server, DnsZone zone, String recordName, String recordType) throws DnsProviderException;
    default String resolveExistingZone(DnsServer server, DnsZone zone) throws DnsProviderException {
        if (!dnsZoneExists(server, zone)) {
            throw new DnsProviderException("Zone not found on provider");
        }
        return null; // Legacy name-addressed providers
    }

    boolean dnsZoneExists(DnsServer server, DnsZone zone);
}
