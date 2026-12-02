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
package org.apache.cloudstack.licensing.windows;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The physical cores Damian's reads found (RECON 3, OS-CLASSIFICATION 3), shipped as {@code host-seed.json}. It never writes: {@code listSplaHosts} offers a
 * match as a suggestion for a host that has no profile, and an administrator applies it with {@code updateSplaHost}.
 */
public final class HostSeed {
    static final String RESOURCE = "/org/apache/cloudstack/licensing/windows/host-seed.json";

    /** A suggested profile and where it came from. */
    public static final class Suggestion {
        public final int sockets;
        public final int coresPerSocket;
        public final String edition;
        public final String source;

        Suggestion(int sockets, int coresPerSocket, String edition, String source) {
            this.sockets = sockets;
            this.coresPerSocket = coresPerSocket;
            this.edition = edition;
            this.source = source;
        }
    }

    private static final class Rule {
        String cluster;
        String host;
        Suggestion suggestion;
    }

    private final List<Rule> rules = new ArrayList<>();

    public HostSeed() {
        try (InputStream in = HostSeed.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return;
            }
            for (JsonNode n : new ObjectMapper().readTree(in).path("rules")) {
                Rule r = new Rule();
                r.cluster = n.hasNonNull("cluster") ? n.get("cluster").asText() : null;
                r.host = n.hasNonNull("host") ? n.get("host").asText() : null;
                r.suggestion = new Suggestion(n.path("sockets").asInt(), n.path("coresPerSocket").asInt(), n.path("edition").asText("none"), n.path("source").asText(""));
                rules.add(r);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + RESOURCE, e);
        }
    }

    /** The first rule that names the host (a domain suffix is ignored) or its cluster, case-insensitive. */
    public Optional<Suggestion> suggest(String clusterName, String hostName) {
        String shortName = hostName == null ? null : hostName.split("\\.")[0];
        for (Rule r : rules) {
            if (r.host != null && shortName != null && r.host.equalsIgnoreCase(shortName)) {
                return Optional.of(r.suggestion);
            }
            if (r.cluster != null && clusterName != null && r.cluster.equalsIgnoreCase(clusterName)) {
                return Optional.of(r.suggestion);
            }
        }
        return Optional.empty();
    }
}
