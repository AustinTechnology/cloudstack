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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import java.util.LinkedHashMap;
import java.util.Map;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The full desired state of a file server, sent to the guest agent (DESIGN 3.4). It is versioned so a field such as {@code transports} (QUIC)
 * can be added later. Core fills {@code identity}, {@code network}, {@code firewall} and {@code directory}; each area lane adds its own section
 * (shares, snapshots) through a {@link DesiredStateContributor} bean. It never contains a secret.
 */
public class DesiredState {
    public static final int VERSION = 1;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public final FileServer server;
    private final Map<String, Object> sections = new LinkedHashMap<>();

    public DesiredState(FileServer server) {
        this.server = server;
    }

    public DesiredState section(String name, Object value) {
        sections.put(name, value);
        return this;
    }

    public Map<String, Object> sections() {
        return sections;
    }

    public String toJson() {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("version", VERSION);
        doc.putAll(sections);
        try {
            return MAPPER.writeValueAsString(doc);
        } catch (JsonProcessingException e) {
            throw new CloudRuntimeException("Cannot render the desired state of file server " + server.uuid, e);
        }
    }
}
