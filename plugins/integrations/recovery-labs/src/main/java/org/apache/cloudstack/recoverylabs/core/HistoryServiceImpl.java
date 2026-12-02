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
package org.apache.cloudstack.recoverylabs.core;

import java.time.Instant;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.RlModel.HistoryRow;
import org.apache.cloudstack.recoverylabs.spi.HistoryService;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class HistoryServiceImpl implements HistoryService {
    private static final Logger LOG = LogManager.getLogger(HistoryServiceImpl.class);

    @Inject
    private RlStore store;

    public HistoryServiceImpl() {
    }

    public HistoryServiceImpl(RlStore store) {
        this.store = store;
    }

    @Override
    public void record(String resourceType, String resourceUuid, String eventType, String description, Long userId) {
        try {
            HistoryRow h = new HistoryRow();
            h.resourceType = StringUtils.abbreviate(resourceType, 32);
            h.resourceUuid = StringUtils.abbreviate(resourceUuid, 64);
            h.eventType = StringUtils.abbreviate(eventType, 64);
            h.description = StringUtils.abbreviate(Redact.text(description), 1024);
            h.userId = userId;
            h.created = Instant.now();
            store.addHistory(h);
        } catch (RuntimeException e) {
            LOG.warn("Could not record Recovery Labs history for {} {}: {}", resourceType, resourceUuid, e.getMessage());
        }
    }
}
