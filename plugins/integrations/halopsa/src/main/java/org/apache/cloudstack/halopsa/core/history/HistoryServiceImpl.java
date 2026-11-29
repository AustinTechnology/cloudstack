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
package org.apache.cloudstack.halopsa.core.history;

import java.time.Instant;
import java.util.UUID;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Writes {@code halo_history}. A failure to record history must never fail the operation being recorded, so errors are logged and swallowed. */
public class HistoryServiceImpl implements HistoryService {
    private static final Logger LOG = LogManager.getLogger(HistoryServiceImpl.class);

    @Override
    public void record(ResourceRef resource, Feature feature, String eventType, String description, Long userId, Long outboxId) {
        record(resource.getType(), resource.getUuid(), feature, eventType, description, userId, outboxId);
    }

    @Override
    public void record(String resourceType, String resourceKey, Feature feature, String eventType, String description, Long userId, Long outboxId) {
        try {
            HaloDb.insert("INSERT INTO cloud.halo_history (uuid, resource_type, resource_uuid, feature, event_type, description, outbox_id, user_id, created) VALUES (?,?,?,?,?,?,?,?,?)",
                    UUID.randomUUID().toString(), resourceType, resourceKey, feature.id(), StringUtils.abbreviate(eventType, 64),
                    StringUtils.abbreviate(description, 2048), outboxId, userId, Instant.now());
        } catch (RuntimeException e) {
            LOG.warn("Could not record HaloPSA history for {} {}: {}", resourceType, resourceKey, e.getMessage());
        }
    }
}
