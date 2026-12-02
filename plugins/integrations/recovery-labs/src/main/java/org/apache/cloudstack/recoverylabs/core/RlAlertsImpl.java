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
import java.util.List;
import java.util.function.BiConsumer;

import javax.inject.Inject;

import org.apache.cloudstack.alert.AlertService;
import org.apache.cloudstack.recoverylabs.spi.RlAlerts;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.alert.AlertManager;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;

/**
 * Alert type 125, {@code ALERT.RECOVERY.LABS} (reserved in Docs/Core/ALERT-TYPES.md). Like the other plugins' alert types it must be listed in
 * {@code alert.allowed.repetitive.types} by the release pre-step, or CloudStack stores only the first alert per type and zone. The previous state of
 * each key is kept in {@code rl_alert_state}, so a management-server restart never re-alerts (the state survives it). A key's first evaluation alerts
 * only when it is a fault: the first run of a job that fails must be seen, the first run that passes is not news.
 */
public class RlAlertsImpl implements RlAlerts {
    private static final Logger LOG = LogManager.getLogger(RlAlertsImpl.class);
    public static final AlertService.AlertType ALERT_TYPE = AlertService.AlertType.generateAlert((short) 125, "ALERT.RECOVERY.LABS");

    @Inject
    private AlertManager alertManager;
    @Inject
    private DataCenterDao dataCenterDao;
    @Inject
    private RlStore store;

    /** A test replaces the sender. */
    private BiConsumer<String, String> sender = this::sendToCloudStack;

    public RlAlertsImpl() {
    }

    public RlAlertsImpl(RlStore store, BiConsumer<String, String> sender) {
        this.store = store;
        this.sender = sender;
    }

    @Override
    public void raiseOnTransition(String key, State newState, String subject, String body) {
        String prev = null;
        try {
            prev = store.alertState(key);
            store.setAlertState(key, newState.name(), Instant.now());
        } catch (RuntimeException e) {
            LOG.warn("Could not keep Recovery Labs alert state for {}: {}", key, e.getMessage());
            return;
        }
        if (prev != null && prev.equals(newState.name())) {
            return;
        }
        if (prev == null && newState == State.OK) {
            return;
        }
        sender.accept(newState == State.OK ? "Recovered: " + subject : subject, body);
    }

    @Override
    public void raise(String subject, String body) {
        sender.accept(subject, body);
    }

    private void sendToCloudStack(String title, String body) {
        try {
            List<DataCenterVO> zones = dataCenterDao.listAll();
            if (zones.isEmpty()) {
                return;
            }
            alertManager.sendAlert(ALERT_TYPE, zones.get(0).getId(), null, StringUtils.abbreviate(title, 250), body);
        } catch (RuntimeException e) {
            LOG.warn("Could not raise Recovery Labs alert '{}': {}", title, e.getMessage());
        }
    }
}
