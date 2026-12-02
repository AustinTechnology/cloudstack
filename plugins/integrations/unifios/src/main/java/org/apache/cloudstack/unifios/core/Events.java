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
package org.apache.cloudstack.unifios.core;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;

/** Controller history rows (the History tab and the billing intervals) and CloudStack action events. */
public final class Events {
    private static final Logger LOG = LogManager.getLogger(Events.class);

    // History types (DESIGN 1.3)
    public static final String CREATED = "CREATED";
    public static final String OBJECTS_APPLIED = "OBJECTS_APPLIED";
    public static final String SETUP_STARTED = "SETUP_STARTED";
    public static final String SETUP_COMPLETED = "SETUP_COMPLETED";
    public static final String SETUP_FAILED = "SETUP_FAILED";
    public static final String RESTORE_PROGRESS = "RESTORE_PROGRESS";
    public static final String PUBLISHED = "PUBLISHED";
    public static final String UNPUBLISHED = "UNPUBLISHED";
    public static final String STATUS_CHANGED = "STATUS_CHANGED";
    public static final String POD_MOVED = "POD_MOVED";
    public static final String PF_REPOINTED = "PF_REPOINTED";
    public static final String PF_FAILED = "PF_FAILED";
    public static final String UPDATE_REQUESTED = "UPDATE_REQUESTED";
    public static final String UPDATE_ROLLED = "UPDATE_ROLLED";
    public static final String UPDATE_REJECTED = "UPDATE_REJECTED";
    public static final String UPDATE_COMPLETED = "UPDATE_COMPLETED";
    public static final String RESTARTED = "RESTARTED";
    public static final String DELETED = "DELETED";
    public static final String RESTORED = "RESTORED";
    public static final String PURGE_STARTED = "PURGE_STARTED";
    public static final String PURGED = "PURGED";
    public static final String DRIFT_CORRECTED = "DRIFT_CORRECTED";

    // CloudStack action event types (DESIGN 1.1)
    public static final String EVT_CONTROLLER_CREATE = "UNIFIOS.CONTROLLER.CREATE";
    public static final String EVT_CONTROLLER_DELETE = "UNIFIOS.CONTROLLER.DELETE";
    public static final String EVT_CONTROLLER_RESTART = "UNIFIOS.CONTROLLER.RESTART";
    public static final String EVT_CONTROLLER_RESTORE = "UNIFIOS.CONTROLLER.RESTORE";
    public static final String EVT_CONTROLLER_PURGE = "UNIFIOS.CONTROLLER.PURGE";
    public static final String EVT_CLUSTER_REGISTER = "UNIFIOS.CLUSTER.REGISTER";
    public static final String EVT_CLUSTER_UPDATE = "UNIFIOS.CLUSTER.UPDATE";
    public static final String EVT_CLUSTER_DELETE = "UNIFIOS.CLUSTER.DELETE";
    public static final String EVT_OFFERING_CREATE = "UNIFIOS.OFFERING.CREATE";
    public static final String EVT_OFFERING_UPDATE = "UNIFIOS.OFFERING.UPDATE";
    public static final String EVT_OFFERING_DELETE = "UNIFIOS.OFFERING.DELETE";

    private Events() {
    }

    /** Writes a History row. Never throws: a history failure must not break the operation that caused it. */
    public static void record(long controllerId, String type, String description, Long userId, Long accountId, String detailsJson) {
        try {
            Db.insert(Sql.EVENT_INSERT, controllerId, type, StringUtils.abbreviate(description, 1000), userId, accountId, detailsJson);
        } catch (RuntimeException e) {
            LOG.warn("Could not record UniFi OS history {} for controller {}: {}", type, controllerId, e.getMessage());
        }
    }

    public static void record(long controllerId, String type, String description) {
        record(controllerId, type, description, null, null, null);
    }

    /** A CloudStack event for the Events page and audit. Never throws. */
    public static void action(Long userId, long accountId, String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(userId == null ? 0L : userId, accountId, EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }
}
