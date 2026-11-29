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
package org.apache.cloudstack.halopsa.assets.sync;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.backup.BackupOfferingVO;
import org.apache.cloudstack.backup.dao.BackupOfferingDao;
import org.apache.cloudstack.halopsa.assets.model.VmSnapshot;
import org.apache.cloudstack.halopsa.assets.plan.AssetAttributes;
import org.apache.commons.lang3.StringUtils;

import com.cloud.dc.ClusterVO;
import com.cloud.dc.DataCenterVO;
import com.cloud.dc.dao.ClusterDao;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.host.HostVO;
import com.cloud.host.dao.HostDao;
import com.cloud.network.dao.IPAddressDao;
import com.cloud.network.dao.IPAddressVO;
import com.cloud.service.ServiceOfferingVO;
import com.cloud.service.dao.ServiceOfferingDao;
import com.cloud.storage.DiskOfferingVO;
import com.cloud.storage.GuestOSVO;
import com.cloud.storage.Volume;
import com.cloud.storage.VMTemplateVO;
import com.cloud.storage.VolumeVO;
import com.cloud.storage.dao.DiskOfferingDao;
import com.cloud.storage.dao.GuestOSDao;
import com.cloud.storage.dao.VMTemplateDao;
import com.cloud.storage.dao.VolumeDao;
import com.cloud.user.AccountVO;
import com.cloud.user.dao.AccountDao;
import com.cloud.vm.NicVO;
import com.cloud.vm.UserVmVO;
import com.cloud.vm.dao.NicDao;
import com.cloud.vm.dao.UserVmDao;
import com.cloud.vm.dao.VMInstanceDetailsDao;

/** Reads every user VM with the attributes DESIGN 6.2 lists. Read-only: it never changes a CloudStack record. */
public class CloudStackVmSource implements VmSource {
    private static final long BYTES_PER_GB = 1024L * 1024L * 1024L;

    @Inject
    private UserVmDao userVmDao;
    @Inject
    private VolumeDao volumeDao;
    @Inject
    private NicDao nicDao;
    @Inject
    private IPAddressDao ipAddressDao;
    @Inject
    private ServiceOfferingDao serviceOfferingDao;
    @Inject
    private DiskOfferingDao diskOfferingDao;
    @Inject
    private VMTemplateDao templateDao;
    @Inject
    private GuestOSDao guestOsDao;
    @Inject
    private DomainDao domainDao;
    @Inject
    private AccountDao accountDao;
    @Inject
    private DataCenterDao dataCenterDao;
    @Inject
    private HostDao hostDao;
    @Inject
    private ClusterDao clusterDao;
    @Inject
    private BackupOfferingDao backupOfferingDao;
    @Inject
    private VMInstanceDetailsDao vmDetailsDao;

    @Override
    public List<VmSnapshot> listVms() {
        List<VmSnapshot> out = new ArrayList<>();
        Map<Long, String> domainPaths = new HashMap<>();
        Map<Long, String> accounts = new HashMap<>();
        Map<Long, String> zones = new HashMap<>();
        Map<Long, String> clusters = new HashMap<>();
        for (UserVmVO vm : userVmDao.listAll()) {
            if (vm.getRemoved() != null) {
                continue;
            }
            out.add(snapshot(vm, domainPaths, accounts, zones, clusters));
        }
        return out;
    }

    private VmSnapshot snapshot(UserVmVO vm, Map<Long, String> domainPaths, Map<Long, String> accounts, Map<Long, String> zones, Map<Long, String> clusters) {
        VmSnapshot s = new VmSnapshot();
        s.uuid = vm.getUuid();
        s.name = vm.getHostName();
        s.displayName = vm.getDisplayName();
        s.instanceName = vm.getInstanceName();
        s.state = vm.getState() == null ? null : vm.getState().name();
        s.hypervisor = vm.getHypervisorType() == null ? null : vm.getHypervisorType().name();
        s.domainId = vm.getDomainId();
        s.accountId = vm.getAccountId();
        s.created = vm.getCreated() == null ? null : Instant.ofEpochMilli(vm.getCreated().getTime());
        s.domainPath = domainPaths.computeIfAbsent(vm.getDomainId(), id -> {
            DomainVO d = domainDao.findByIdIncludingRemoved(id);
            return d == null ? null : d.getPath();
        });
        s.account = accounts.computeIfAbsent(vm.getAccountId(), id -> {
            AccountVO a = accountDao.findByIdIncludingRemoved(id);
            return a == null ? null : a.getAccountName();
        });
        s.zone = zones.computeIfAbsent(vm.getDataCenterId(), id -> {
            DataCenterVO z = dataCenterDao.findById(id);
            return z == null ? null : z.getName();
        });
        Long hostId = vm.getHostId() != null ? vm.getHostId() : vm.getLastHostId();
        if (hostId != null) {
            s.cluster = clusters.computeIfAbsent(hostId, id -> {
                HostVO h = hostDao.findById(id);
                ClusterVO c = h == null || h.getClusterId() == null ? null : clusterDao.findById(h.getClusterId());
                return c == null ? null : c.getName();
            });
        }
        ServiceOfferingVO so = serviceOfferingDao.findByIdIncludingRemoved(vm.getServiceOfferingId());
        if (so != null) {
            s.serviceOffering = so.getName();
        }
        cpuAndRam(s, vm, so);
        VMTemplateVO t = templateDao.findByIdIncludingRemoved(vm.getTemplateId());
        if (t != null) {
            s.template = t.getName();
        }
        GuestOSVO os = guestOsDao.findByIdIncludingRemoved(vm.getGuestOSId());
        if (os != null) {
            s.os = os.getDisplayName();
        }
        if (vm.getBackupOfferingId() != null) {
            BackupOfferingVO b = backupOfferingDao.findByIdIncludingRemoved(vm.getBackupOfferingId());
            s.backupOffering = b == null ? null : b.getName();
        }
        for (VolumeVO v : volumeDao.findByInstance(vm.getId())) {
            if (v.getState() == Volume.State.Destroy || v.getState() == Volume.State.Expunging || v.getState() == Volume.State.Expunged) {
                continue;
            }
            DiskOfferingVO d = v.getDiskOfferingId() > 0 ? diskOfferingDao.findByIdIncludingRemoved(v.getDiskOfferingId()) : null;
            long size = v.getSize() == null ? 0 : v.getSize();
            s.disks.add(new VmSnapshot.Disk(v.getName(), (size + BYTES_PER_GB - 1) / BYTES_PER_GB, AssetAttributes.tierOf(d == null ? null : d.getName())));
        }
        for (NicVO n : nicDao.listByVmId(vm.getId())) {
            if (StringUtils.isNotBlank(n.getIPv4Address())) {
                s.nicIps.add(n.getIPv4Address());
            }
        }
        for (IPAddressVO ip : ipAddressDao.listByAssociatedVmId(vm.getId())) {
            if (ip.getAddress() != null && !s.publicIps.contains(ip.getAddress().addr())) {
                s.publicIps.add(ip.getAddress().addr());
            }
        }
        return s;
    }

    /** vCPU and RAM come from the offering, or from the VM details for a custom (dynamic) offering. */
    private void cpuAndRam(VmSnapshot s, UserVmVO vm, ServiceOfferingVO so) {
        Integer cpu = so == null ? null : so.getCpu();
        Integer ram = so == null ? null : so.getRamSize();
        if (cpu == null || ram == null) {
            Map<String, String> d = vmDetailsDao.listDetailsKeyPairs(vm.getId());
            cpu = cpu != null ? cpu : parseInt(d.get("cpuNumber"));
            ram = ram != null ? ram : parseInt(d.get("memory"));
        }
        s.vcpu = cpu == null ? 0 : cpu;
        s.ramMb = ram == null ? 0 : ram;
    }

    private static Integer parseInt(String v) {
        try {
            return v == null ? null : Integer.valueOf(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
