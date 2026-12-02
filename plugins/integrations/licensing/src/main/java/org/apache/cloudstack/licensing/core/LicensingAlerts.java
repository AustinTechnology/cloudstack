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

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import javax.inject.Inject;

import org.apache.cloudstack.alert.AlertService;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.alert.AlertManager;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;

/**
 * Alert type 126, {@code ALERT.LICENSING} (DESIGN 10). Alerts fire on transitions only: the first evaluation of a subject after a restart never
 * alerts (its previous state is unknown). One summary alert per subject names the count and up to {@link #MAX_NAMED} members, the rest is in the UI.
 * Lanes raise their own subjects through {@link #raiseOnSet}.
 */
public class LicensingAlerts {
    private static final Logger LOG = LogManager.getLogger(LicensingAlerts.class);
    public static final AlertService.AlertType ALERT_TYPE = AlertService.AlertType.generateAlert((short) 126, "ALERT.LICENSING");
    static final int MAX_NAMED = 10;

    @Inject
    private AlertManager alertManager;
    @Inject
    private DataCenterDao dataCenterDao;

    private final Map<String, Set<String>> last = new ConcurrentHashMap<>();

    /**
     * Records the current members of a subject. Raises an alert when members appear that were not in the previous set, and a "Recovered" alert when a
     * non-empty set becomes empty. The first call for a key only records.
     *
     * @param describe turns the new members into the alert body
     * @return true when an alert was sent
     */
    public boolean raiseOnSet(String key, Set<String> members, String subject, Function<Set<String>, String> describe) {
        Set<String> now = new TreeSet<>(members);
        Set<String> prev = last.put(key, now);
        if (prev == null) {
            return false;
        }
        Set<String> added = new TreeSet<>(now);
        added.removeAll(prev);
        if (!added.isEmpty()) {
            send(subject, describe.apply(added));
            return true;
        }
        if (!prev.isEmpty() && now.isEmpty()) {
            send("Recovered: " + subject, "No longer applies.");
            return true;
        }
        return false;
    }

    /** One-off alert with no state (for example a due date). */
    public void raise(String subject, String body) {
        send(subject, body);
    }

    /** Names up to ten members and the rest as a count. */
    public static String named(Set<String> members) {
        int n = 0;
        StringBuilder b = new StringBuilder();
        for (String m : members) {
            if (n++ < MAX_NAMED) {
                b.append(n > 1 ? ", " : "").append(m);
            }
        }
        if (members.size() > MAX_NAMED) {
            b.append(" and ").append(members.size() - MAX_NAMED).append(" more");
        }
        return b.toString();
    }

    private void send(String title, String body) {
        try {
            List<DataCenterVO> zones = dataCenterDao.listAll();
            if (zones.isEmpty()) {
                return;
            }
            alertManager.sendAlert(ALERT_TYPE, zones.get(0).getId(), null, StringUtils.abbreviate(title, 250), body);
        } catch (RuntimeException e) {
            LOG.warn("Could not raise Licensing alert '{}': {}", title, e.getMessage());
        }
    }
}
