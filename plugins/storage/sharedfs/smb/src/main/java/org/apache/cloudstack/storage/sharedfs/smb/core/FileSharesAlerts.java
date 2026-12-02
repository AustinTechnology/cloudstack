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

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.apache.cloudstack.alert.AlertService;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.alert.AlertManager;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;

/**
 * Alert type 127, {@code ALERT.FILE.SHARES} (DESIGN 9.4; reserved in {@code Docs/Core/ALERT-TYPES.md}). It must be listed in
 * {@code alert.allowed.repetitive.types} by the release pre-step, or CloudStack stores only the first alert per type and zone. Fires on
 * transitions only: the first evaluation after a restart never alerts, because the previous state is unknown.
 */
public class FileSharesAlerts {
    private static final Logger LOG = LogManager.getLogger(FileSharesAlerts.class);
    public static final AlertService.AlertType ALERT_TYPE = AlertService.AlertType.generateAlert((short) 127, "ALERT.FILE.SHARES");

    /** The two states of a thing that is watched. */
    public enum State { OK, PROBLEM }

    @Inject
    private AlertManager alertManager;
    @Inject
    private DataCenterDao dataCenterDao;

    private final Map<String, State> last = new ConcurrentHashMap<>();

    /** Alerts when {@code key} changes state (and says "Recovered" on the way back); the first call for a key only records it. */
    public void raiseOnTransition(String key, State newState, String subject, String body) {
        State prev = last.put(key, newState);
        if (prev == null || prev == newState) {
            return;
        }
        send(newState == State.OK ? "Recovered: " + subject : subject, body);
    }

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
            LOG.warn("Could not raise File Shares alert '{}': {}", title, e.getMessage());
        }
    }
}
