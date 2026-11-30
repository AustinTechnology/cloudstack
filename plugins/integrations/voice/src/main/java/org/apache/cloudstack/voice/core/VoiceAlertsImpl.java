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
package org.apache.cloudstack.voice.core;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.apache.cloudstack.alert.AlertService;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.alert.AlertManager;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;

/**
 * Alert type 122, {@code ALERT.VOICE}. It must be listed in {@code alert.allowed.repetitive.types} by the release pre-step, or CloudStack stores
 * only the first alert per type and zone. Fires on transitions only: the first evaluation after a restart never alerts.
 */
public class VoiceAlertsImpl implements VoiceAlerts {
    private static final Logger LOG = LogManager.getLogger(VoiceAlertsImpl.class);
    public static final AlertService.AlertType ALERT_TYPE = AlertService.AlertType.generateAlert((short) 122, "ALERT.VOICE");

    @Inject
    private AlertManager alertManager;
    @Inject
    private DataCenterDao dataCenterDao;

    private final Map<String, State> last = new ConcurrentHashMap<>();

    @Override
    public void raiseOnTransition(String key, State newState, String subject, String body) {
        State prev = last.put(key, newState);
        if (prev == null || prev == newState) {
            return;
        }
        send(newState == State.OK ? "Recovered: " + subject : subject, body);
    }

    @Override
    public void raise(String subject, String body) {
        send(subject, body);
    }

    private void send(String title, String body) {
        try {
            List<DataCenterVO> zones = dataCenterDao.listAll();
            if (zones.isEmpty()) {
                return;
            }
            alertManager.sendAlert(ALERT_TYPE, zones.get(0).getId(), null, StringUtils.abbreviate(title, 250), body);
        } catch (RuntimeException e) {
            LOG.warn("Could not raise Voice alert '{}': {}", title, e.getMessage());
        }
    }
}
