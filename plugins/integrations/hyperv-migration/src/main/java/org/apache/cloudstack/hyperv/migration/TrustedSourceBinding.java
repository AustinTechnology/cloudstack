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

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Resolves inventory requests exclusively from persisted, server-owned source records.
 * Never accept endpoints, transport, CA paths, or vault refs from an API caller.
 */
public final class TrustedSourceBinding {
    private static final Pattern HOST = Pattern.compile("(?i)(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)(?:\\.(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?))*");

    public enum Transport { NTLM, HTTPS }

    /** Stored record shape; endpoints and trustProfile are written only by root-admin setup APIs. */
    public static final class SourceRecord {
        private final String uuid;
        private final String name;
        private final List<String> enrolledHosts;
        private final Transport transport;
        private final String trustProfile;
        private final String credentialReference;
        private final boolean configured;

        public SourceRecord(String uuid, String name, List<String> enrolledHosts, Transport transport,
                            String trustProfile, String credentialReference, boolean configured) {
            this.uuid = uuid;
            this.name = name;
            this.enrolledHosts = enrolledHosts == null ? List.of() : List.copyOf(enrolledHosts);
            this.transport = transport;
            this.trustProfile = trustProfile;
            this.credentialReference = credentialReference;
            this.configured = configured;
        }

        public String uuid() { return uuid; }
        public String name() { return name; }
        public List<String> enrolledHosts() { return enrolledHosts; }
        public Transport transport() { return transport; }
        public String trustProfile() { return trustProfile; }
        public String credentialReference() { return credentialReference; }
        public boolean configured() { return configured; }
    }

    /** Request fields are deliberately limited to the selected saved source UUID. */
    public static final class InventorySelection {
        private final String sourceUuid;
        public InventorySelection(String sourceUuid) { this.sourceUuid = sourceUuid; }
        public String sourceUuid() { return sourceUuid; }
    }

    @FunctionalInterface
    public interface SourceRepository {
        SourceRecord findByUuid(String uuid);
    }

    public Map<String, Object> inventoryArgs(InventorySelection selection, SourceRepository repository) {
        if (selection == null || !isUuid(selection.sourceUuid())) {
            throw new IllegalArgumentException("A valid saved source is required");
        }
        SourceRecord source = repository.findByUuid(selection.sourceUuid());
        if (source == null || !source.uuid().equalsIgnoreCase(selection.sourceUuid())) {
            throw new IllegalArgumentException("Saved source not found");
        }
        validateRecord(source);
        if (!source.configured()) {
            throw new IllegalStateException("Saved source credentials are not configured");
        }
        return Map.of("source_id", source.uuid(), "hosts", source.enrolledHosts(),
                "transport", source.transport().name().toLowerCase(java.util.Locale.ROOT),
                "tls", Map.of("verify", true, "trust_profile", source.trustProfile()));
    }

    public static void validateRecord(SourceRecord source) {
        if (source == null || !isUuid(source.uuid()) || source.name() == null || source.name().isBlank()
                || source.enrolledHosts().isEmpty() || source.enrolledHosts().size() > 32 || source.transport() == null
                || source.trustProfile() == null || !source.trustProfile().matches("[a-z0-9][a-z0-9-]{0,63}")
                || !expectedCredentialReference(source.uuid()).equals(source.credentialReference())) {
            throw new IllegalArgumentException("Invalid saved source configuration");
        }
        for (String host : source.enrolledHosts()) {
            if (host != null && host.matches("[0-9.]+")) { NodeCatalog.ips(host); }
            if (host == null || !HOST.matcher(host).matches() || host.contains("..")) {
                throw new IllegalArgumentException("Invalid enrolled source host");
            }
        }
    }

    public static String expectedCredentialReference(String sourceUuid) {
        if (!isUuid(sourceUuid)) {
            throw new IllegalArgumentException("Invalid source identifier");
        }
        return "hvmigrate/" + UUID.fromString(sourceUuid).toString() + "/winrm";
    }

    private static boolean isUuid(String value) {
        if (value == null) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
