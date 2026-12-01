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
package org.apache.cloudstack.cephcapacity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

import org.apache.cloudstack.cephcapacity.api.command.ListCephCapacityCmd;
import org.apache.cloudstack.cephcapacity.api.response.CephCapacityResponse;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.cloudstack.storage.datastore.db.PrimaryDataStoreDao;
import org.apache.cloudstack.storage.datastore.db.StoragePoolDetailsDao;
import org.apache.cloudstack.storage.datastore.db.StoragePoolVO;
import org.apache.commons.lang3.StringUtils;

import com.cloud.capacity.Capacity;
import com.cloud.capacity.CapacityVO;
import com.cloud.capacity.dao.CapacityDao;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.storage.ScopeType;
import com.cloud.storage.Storage.StoragePoolType;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.concurrency.NamedThreadFactory;

/**
 * Reads Ceph capacity from the active mgr every few minutes (per zone, read-only) and combines it with the zone's
 * primary storage pools on request. Nothing here changes CloudStack's allocator or listCapacity.
 */
public class CephCapacityManagerImpl extends ManagerBase implements CephCapacityService, Configurable {

    static final ConfigKey<String> DashboardUrls = new ConfigKey<>("Advanced", String.class, "ceph.capacity.dashboard.urls", "",
            "Comma-separated Ceph Dashboard base URLs of every mgr (https://<mgr>:8443); tried in order, only the active mgr answers. "
                    + "Empty disables the Ceph rows of the dashboard Storage card for the zone.", true, ConfigKey.Scope.Zone);
    static final ConfigKey<String> PrometheusUrls = new ConfigKey<>("Advanced", String.class, "ceph.capacity.prometheus.urls", "",
            "Comma-separated mgr Prometheus module base URLs of every mgr (http://<mgr>:9283); tried in order.", true, ConfigKey.Scope.Zone);
    static final ConfigKey<String> DashboardUsername = new ConfigKey<>("Advanced", String.class, "ceph.capacity.dashboard.username", "",
            "Ceph Dashboard user with the read-only role.", true, ConfigKey.Scope.Zone);
    static final ConfigKey<String> DashboardPassword = new ConfigKey<>("Secure", String.class, "ceph.capacity.dashboard.password", "",
            "Password of the Ceph Dashboard read-only user.", true, ConfigKey.Scope.Zone);
    static final ConfigKey<String> DashboardTlsName = new ConfigKey<>("Advanced", String.class, "ceph.capacity.dashboard.tls.name", "",
            "DNS name on the mgr dashboard certificate, checked instead of the URL host when the URLs use mgr IPs. "
                    + "Empty checks the URL host.", true, ConfigKey.Scope.Zone);
    static final ConfigKey<Integer> CollectorInterval = new ConfigKey<>("Advanced", Integer.class, "ceph.capacity.collector.interval", "300",
            "Seconds between reads of Ceph capacity for the dashboard. Takes effect after a management server restart.", false);
    static final ConfigKey<String> ExcludedPools = new ConfigKey<>("Advanced", String.class, "storage.dashboard.excluded.pools", "ext-qnap-nfs",
            "Comma-separated primary storage pool names left out of the dashboard Storage card's per-pool rows.", true);

    static final int HTTP_TIMEOUT_MS = 20000;

    @Inject
    private DataCenterDao dataCenterDao;
    @Inject
    private PrimaryDataStoreDao primaryDataStoreDao;
    @Inject
    private StoragePoolDetailsDao storagePoolDetailsDao;
    @Inject
    private CapacityDao capacityDao;

    static class ZoneState {
        volatile CephSnapshot snapshot;
        volatile String error;
    }

    private final Map<Long, ZoneState> states = new ConcurrentHashMap<>();
    private ScheduledExecutorService executor;

    @Override
    public boolean start() {
        int seconds = CollectorInterval.value() == null ? 0 : CollectorInterval.value();
        if (seconds > 0) {
            executor = Executors.newScheduledThreadPool(1, new NamedThreadFactory("CephCapacityCollector"));
            executor.scheduleWithFixedDelay(new ManagedContextRunnable() {
                @Override
                protected void runInContext() {
                    collectAll();
                }
            }, 30, seconds, TimeUnit.SECONDS);
        }
        return true;
    }

    @Override
    public boolean stop() {
        if (executor != null) {
            executor.shutdownNow();
        }
        return true;
    }

    private static boolean configured(long zoneId) {
        return StringUtils.isNotBlank(DashboardUrls.valueIn(zoneId)) && StringUtils.isNotBlank(PrometheusUrls.valueIn(zoneId));
    }

    void collectAll() {
        for (DataCenterVO zone : dataCenterDao.listAll()) {
            if (configured(zone.getId())) {
                collect(zone);
            } else {
                states.remove(zone.getId());
            }
        }
    }

    void collect(DataCenterVO zone) {
        long id = zone.getId();
        ZoneState st = states.computeIfAbsent(id, k -> new ZoneState());
        CephMgrClient client = new CephMgrClient(DashboardUrls.valueIn(id), PrometheusUrls.valueIn(id), DashboardUsername.valueIn(id),
                DashboardPassword.valueIn(id), DashboardTlsName.valueIn(id), HTTP_TIMEOUT_MS);
        try {
            st.snapshot = client.fetch();
            st.error = null;
            logger.debug("Ceph capacity for zone {} read from {} and {}", zone.getName(), st.snapshot.dashboardUrl, st.snapshot.prometheusUrl);
        } catch (Exception e) {
            // Keep the previous snapshot; the dashboard shows its age and this error.
            st.error = e.getMessage();
            logger.warn("Ceph capacity read for zone {} failed: {}", zone.getName(), e.getMessage());
        }
    }

    List<CephCapacityCalculator.CsPool> csPools(long zoneId) {
        List<CephCapacityCalculator.CsPool> out = new ArrayList<>();
        for (StoragePoolVO vo : primaryDataStoreDao.listByDataCenterId(zoneId)) {
            CephCapacityCalculator.CsPool p = new CephCapacityCalculator.CsPool();
            p.uuid = vo.getUuid();
            p.name = vo.getName();
            p.path = vo.getPath();
            p.hostScope = vo.getScope() == ScopeType.HOST;
            p.capacityBytes = vo.getCapacityBytes();
            p.usedBytes = vo.getUsedBytes();
            Map<String, String> details = storagePoolDetailsDao.listDetailsKeyPairs(vo.getId());
            String backing = details.get("externalBacking");
            p.rbd = vo.getPoolType() == StoragePoolType.RBD || CephCapacityCalculator.isExternalRbd(backing);
            p.dataPoolDetail = CephCapacityCalculator.dataPoolFromDetails(details.get(CephCapacityCalculator.RBD_DATA_POOL_DETAIL), backing);
            // Same figure as listStoragePools disksizeallocated.
            CapacityVO cap = capacityDao.findByHostIdType(vo.getId(), Capacity.CAPACITY_TYPE_STORAGE_ALLOCATED);
            p.allocatedBytes = cap == null ? 0L : cap.getUsedCapacity() + cap.getReservedCapacity();
            out.add(p);
        }
        return out;
    }

    static Set<String> excludedPools() {
        Set<String> out = new HashSet<>();
        String v = ExcludedPools.value();
        if (v != null) {
            for (String s : Arrays.asList(v.split(","))) {
                if (StringUtils.isNotBlank(s)) {
                    out.add(s.trim());
                }
            }
        }
        return out;
    }

    @Override
    public List<CephCapacityResponse> listCephCapacity(Long zoneId, boolean refresh) {
        List<DataCenterVO> zones = new ArrayList<>();
        if (zoneId != null) {
            DataCenterVO z = dataCenterDao.findById(zoneId);
            if (z == null) {
                throw new InvalidParameterValueException("Zone not found");
            }
            zones.add(z);
        } else {
            zones.addAll(dataCenterDao.listAll());
        }
        List<CephCapacityResponse> out = new ArrayList<>();
        for (DataCenterVO z : zones) {
            if (!configured(z.getId())) {
                continue;
            }
            if (refresh || states.get(z.getId()) == null) {
                collect(z);
            }
            ZoneState st = states.get(z.getId());
            CephSnapshot snap = st == null ? null : st.snapshot;
            CephCapacityResponse r = CephCapacityCalculator.compute(snap, csPools(z.getId()), excludedPools());
            r.setZoneId(z.getUuid());
            r.setZoneName(z.getName());
            r.setError(st == null ? null : st.error);
            if (snap != null) {
                r.setSource(snap.dashboardUrl + " " + snap.prometheusUrl);
            }
            r.setObjectName("cephcapacity");
            out.add(r);
        }
        return out;
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListCephCapacityCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return CephCapacityService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {DashboardUrls, PrometheusUrls, DashboardUsername, DashboardPassword, DashboardTlsName,
            CollectorInterval, ExcludedPools};
    }
}
