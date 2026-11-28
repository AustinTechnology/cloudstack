// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

public class TrustedSourceBindingTest {
    private static final String SOURCE = "7d2a3e50-16a2-4b28-9af1-3d7f3f57a11a";
    private static final String OTHER = "e81f704f-d553-4b96-91b0-1e646d8b8792";
    private final TrustedSourceBinding binding = new TrustedSourceBinding();

    private TrustedSourceBinding.SourceRecord record(String id) {
        return new TrustedSourceBinding.SourceRecord(id, "Synthetic cluster", List.of("hv01.example.test", "hv02.example.test"),
                TrustedSourceBinding.Transport.NTLM, "trust-profile-01", TrustedSourceBinding.expectedCredentialReference(id), true);
    }

    @Test
    public void inventoryRequestUsesOnlySavedServerBinding() {
        AtomicInteger lookups = new AtomicInteger();
        Map<String, Object> args = binding.inventoryArgs(new TrustedSourceBinding.InventorySelection(SOURCE), id -> {
            lookups.incrementAndGet();
            return record(id);
        });
        assertEquals(1, lookups.get());
        assertEquals(Map.of("hosts", List.of("hv01.example.test", "hv02.example.test")), ((Map<?, ?>) ((Map<?, ?>) args.get("source")).get("endpoint")));
        assertEquals("hvmigrate/" + SOURCE + "/winrm", ((Map<?, ?>) args.get("source")).get("credential_ref"));
        assertEquals(Map.of("verify", true, "trust_profile", "trust-profile-01"), ((Map<?, ?>) ((Map<?, ?>) args.get("source")).get("tls")));
        assertFalse(args.toString().contains("password"));
    }

    @Test
    public void sourceSubstitutionRejectedBeforeCredentialResolution() {
        AtomicInteger credentialLookups = new AtomicInteger();
        assertThrows(IllegalArgumentException.class, () -> binding.inventoryArgs(
                new TrustedSourceBinding.InventorySelection(SOURCE), requested -> record(OTHER)));
        assertEquals("No credential resolver is invoked by source binding", 0, credentialLookups.get());
    }

    @Test
    public void callerCannotSupplyAnEndpointOrCredentialReference() {
        assertThrows(IllegalArgumentException.class, () -> binding.inventoryArgs(
                new TrustedSourceBinding.InventorySelection(SOURCE), ignored -> null));
        assertThrows(IllegalArgumentException.class, () -> binding.inventoryArgs(
                new TrustedSourceBinding.InventorySelection("https://evil.example/path"), ignored -> record(SOURCE)));
    }

    @Test
    public void invalidHostAndCredentialReferenceAreRejected() {
        TrustedSourceBinding.SourceRecord badHost = new TrustedSourceBinding.SourceRecord(SOURCE, "Synthetic", List.of("hv01.example.test;id"),
                TrustedSourceBinding.Transport.NTLM, "trust-profile-01", TrustedSourceBinding.expectedCredentialReference(SOURCE), true);
        assertThrows(IllegalArgumentException.class, () -> TrustedSourceBinding.validateRecord(badHost));
        TrustedSourceBinding.SourceRecord badRef = new TrustedSourceBinding.SourceRecord(SOURCE, "Synthetic", List.of("hv01.example.test"),
                TrustedSourceBinding.Transport.NTLM, "trust-profile-01", "hvmigrate/other/winrm", true);
        assertThrows(IllegalArgumentException.class, () -> TrustedSourceBinding.validateRecord(badRef));
    }

    @Test
    public void unconfiguredCredentialFailsClosed() {
        TrustedSourceBinding.SourceRecord source = new TrustedSourceBinding.SourceRecord(SOURCE, "Synthetic", List.of("hv01.example.test"),
                TrustedSourceBinding.Transport.NTLM, "trust-profile-01", TrustedSourceBinding.expectedCredentialReference(SOURCE), false);
        assertThrows(IllegalStateException.class, () -> binding.inventoryArgs(
                new TrustedSourceBinding.InventorySelection(SOURCE), ignored -> source));
        assertTrue(source.credentialReference().startsWith("hvmigrate/"));
    }
}
