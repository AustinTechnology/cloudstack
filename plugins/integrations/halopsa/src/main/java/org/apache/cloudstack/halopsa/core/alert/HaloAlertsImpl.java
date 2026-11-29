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
package org.apache.cloudstack.halopsa.core.alert;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.apache.cloudstack.alert.AlertService;
import org.apache.cloudstack.halopsa.spi.AlertSilencer;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.alert.AlertManager;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;

/**
 * Raises CloudStack alerts of type 121 {@code ALERT.HALOPSA} (DESIGN P19; 120 is Site Connections). Only on a change of state; the first
 * state seen for a key after a restart is stored silently, so a restart never floods alerts.
 */
public class HaloAlertsImpl implements HaloAlerts {
    private static final Logger LOG = LogManager.getLogger(HaloAlertsImpl.class);
    public static final AlertService.AlertType ALERT_TYPE = AlertService.AlertType.generateAlert((short) 121, "ALERT.HALOPSA");

    @Inject
    private AlertManager alertManager;
    @Inject
    private DataCenterDao dataCenterDao;
    @Inject
    private List<AlertSilencer> silencers;

    private final Map<String, State> last = new ConcurrentHashMap<>();

    @Override
    public void raiseOnTransition(String key, State newState, String subject, String body) {
        State prev = last.put(key, newState);
        if (prev == null || prev == newState) {
            return;
        }
        for (AlertSilencer s : silencers) {
            if (s.isSilenced(key)) {
                return;
            }
        }
        try {
            List<DataCenterVO> zones = dataCenterDao.listAll();
            if (zones.isEmpty()) {
                return;
            }
            String title = newState == State.OK ? "Recovered: " + subject : subject;
            alertManager.sendAlert(ALERT_TYPE, zones.get(0).getId(), null, StringUtils.abbreviate(title, 250), body);
        } catch (RuntimeException e) {
            LOG.warn("Could not raise HaloPSA alert {}: {}", key, e.getMessage());
        }
    }
}
