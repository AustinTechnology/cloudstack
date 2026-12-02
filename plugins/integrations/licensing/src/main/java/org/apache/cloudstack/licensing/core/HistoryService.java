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
package org.apache.cloudstack.licensing.core;

import java.time.Instant;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** The per-resource History (DESIGN 2.1): one row per change, written by every API write and by the engine. Never throws: History must not fail the action. */
public class HistoryService {
    private static final Logger LOG = LogManager.getLogger(HistoryService.class);

    public void record(String resourceType, String resourceUuid, String eventType, String description, Long userId) {
        try {
            LicensingDb.insert("INSERT INTO cloud.spla_history (uuid, resource_type, resource_uuid, event_type, description, user_id, created) VALUES (?,?,?,?,?,?,?)",
                    UUID.randomUUID().toString(), StringUtils.abbreviate(resourceType, 32), StringUtils.abbreviate(resourceUuid, 64),
                    StringUtils.abbreviate(eventType, 64), StringUtils.abbreviate(description, 1024), userId, Instant.now());
        } catch (RuntimeException e) {
            LOG.warn("Could not record Licensing history for {} {}: {}", resourceType, resourceUuid, e.getMessage());
        }
    }
}
