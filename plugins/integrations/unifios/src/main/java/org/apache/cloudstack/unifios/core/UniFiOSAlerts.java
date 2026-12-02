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

import java.time.Instant;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.alert.AlertService;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.alert.AlertManager;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;

/**
 * Alert type 124, {@code ALERT.UNIFIOS}. It must be listed in {@code alert.allowed.repetitive.types} by the release pre-step, or CloudStack stores
 * only the first alert per type and zone. Transition rules live in {@link AlertGate}.
 */
public class UniFiOSAlerts {
    private static final Logger LOG = LogManager.getLogger(UniFiOSAlerts.class);
    public static final AlertService.AlertType ALERT_TYPE = AlertService.AlertType.generateAlert((short) 124, "ALERT.UNIFIOS");

    @Inject
    private AlertManager alertManager;
    @Inject
    private DataCenterDao dataCenterDao;

    private final AlertGate gate = new AlertGate();

    /** Reports the controller's new status; sends an alert on a fault or a recovery only. */
    public void controllerStatus(String key, Status status, String subjectName, String domainName, String detail) {
        AlertGate.Decision d = gate.onStatus(key, status, Instant.now());
        String what = "UniFi OS " + subjectName + (domainName == null ? "" : " (" + domainName + ")");
        if (d == AlertGate.Decision.FAULT) {
            send(what + " is " + status.label() + (detail == null ? "" : ": " + detail), detail == null ? what : detail);
        } else if (d == AlertGate.Decision.RECOVERY) {
            send("Recovered: " + what + " is Running", what + " is Running again");
        }
    }

    /** A one-off or cluster-level alert, at most once an hour per key. */
    public void once(String key, String subject, String body) {
        if (gate.throttle(key, Instant.now())) {
            send(subject, body);
        }
    }

    public void forget(String key) {
        gate.forget(key);
    }

    private void send(String title, String body) {
        try {
            List<DataCenterVO> zones = dataCenterDao.listAll();
            if (zones.isEmpty()) {
                return;
            }
            alertManager.sendAlert(ALERT_TYPE, zones.get(0).getId(), null, StringUtils.abbreviate(title, 250), body);
        } catch (RuntimeException e) {
            LOG.warn("Could not raise UniFi OS alert '{}': {}", title, e.getMessage());
        }
    }
}
