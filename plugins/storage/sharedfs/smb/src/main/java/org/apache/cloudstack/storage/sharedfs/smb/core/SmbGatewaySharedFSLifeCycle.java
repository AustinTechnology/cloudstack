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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiCommandResourceType;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.extensions.manager.ExtensionsManager;
import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.lifecycle.StorageVmSharedFSLifeCycle;
import org.apache.commons.lang3.StringUtils;

import com.cloud.agent.api.Answer;
import com.cloud.dc.DataCenter;
import com.cloud.dc.dao.DataCenterDao;
import com.cloud.exception.InsufficientCapacityException;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.exception.OperationTimedoutException;
import com.cloud.exception.ResourceAllocationException;
import com.cloud.exception.ResourceUnavailableException;
import com.cloud.hypervisor.Hypervisor;
import com.cloud.network.Network;
import com.cloud.network.dao.NetworkDao;
import com.cloud.network.dao.NetworkVO;
import com.cloud.offering.ServiceOffering;
import com.cloud.service.dao.ServiceOfferingDao;
import com.cloud.storage.LaunchPermissionVO;
import com.cloud.storage.VMTemplateVO;
import com.cloud.storage.Volume;
import com.cloud.storage.VolumeApiService;
import com.cloud.storage.VolumeVO;
import com.cloud.storage.dao.VMTemplateDao;
import com.cloud.storage.dao.VolumeDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.uservm.UserVm;
import com.cloud.utils.Pair;
import com.cloud.utils.exception.CloudRuntimeException;
import com.cloud.vm.UserVmManager;
import com.cloud.vm.UserVmVO;

/**
 * Start, stop, expunge, redeploy and resize of the gateway VM are the stock ones, so this class extends the stock lifecycle and replaces only
 * what differs: the prerequisites, the deployment (flavour template, External hypervisor, bootstrap through the guest agent) and the
 * authorisation hook (DESIGN 3.2 items 4 and 5).
 */
public class SmbGatewaySharedFSLifeCycle extends StorageVmSharedFSLifeCycle {
    @Inject
    private AccountManager smbAccountMgr;
    @Inject
    private ServiceOfferingDao smbServiceOfferingDao;
    @Inject
    private VMTemplateDao smbTemplateDao;
    @Inject
    private VolumeDao smbVolumeDao;
    @Inject
    private VolumeApiService smbVolumeApiService;
    @Inject
    private NetworkDao smbNetworkDao;
    @Inject
    private FileServerStore servers;
    @Inject
    private HistoryStore history;
    @Inject
    private FileSharesAccess access;
    @Inject
    private FileServerAgent agent;
    @Inject
    private FileServerService service;
    @Inject
    private DataCenterDao smbDataCenterDao;
    @Inject
    private ExtensionsManager smbExtensionsManager;

    /** Resolves a template by UUID or ID; null when the setting is blank or names nothing. */
    VMTemplateVO templateOf(String flavor, long zoneId) {
        if (FileSharesConfig.templateKey(flavor) == null) {
            return null;
        }
        String value = FileSharesConfig.templateKey(flavor).valueIn(zoneId);
        if (StringUtils.isBlank(value)) {
            return null;
        }
        VMTemplateVO t = smbTemplateDao.findByUuid(value.trim());
        if (t == null && value.trim().matches("[0-9]+")) {
            t = smbTemplateDao.findById(Long.parseLong(value.trim()));
        }
        return t;
    }

    @Override
    public void checkPrerequisites(DataCenter zone, Long serviceOfferingId) {
        ServiceOffering offering = smbServiceOfferingDao.findById(serviceOfferingId);
        if (offering == null) {
            throw new InvalidParameterValueException("Unable to find the service offering " + serviceOfferingId);
        }
        if (!FileSharesConfig.allowed(FileSharesConfig.ServiceOfferings.valueIn(zone.getId()), offering.getId(), offering.getUuid())) {
            throw new InvalidParameterValueException("This service offering is not allowed for file servers in this zone");
        }
        if (!offering.isOfferHA()) {
            throw new InvalidParameterValueException("The service offering of a file server must be HA enabled");
        }
    }

    @Override
    public void authorizeOperation(SharedFS sharedFS, Operation operation, Account caller) {
        access.authorize(sharedFS, operation, caller);
    }

    @Override
    public void onExpunge(SharedFS sharedFS) {
        FileServer s = servers.findBySharedFs(sharedFS.getId());
        if (s != null) {
            history.record(s.id, null, "SERVER.EXPUNGE", "File server expunged", CallContext.current().getCallingUserId());
            servers.markRemoved(sharedFS.getId());
        }
    }

    @Override
    public Pair<Long, Long> deploySharedFS(SharedFS sharedFS, Long networkId, Long diskOfferingId, Long size, Long minIops, Long maxIops)
            throws ResourceUnavailableException, InsufficientCapacityException, ResourceAllocationException, OperationTimedoutException {
        FileServer server = servers.findBySharedFs(sharedFS.getId());
        if (server == null) {
            throw new CloudRuntimeException("The file server has no SMB detail; create it with createFileServer");
        }
        FileServerFlavor flavor = agent.requireFlavor(server);
        VMTemplateVO template = templateOf(server.flavor, sharedFS.getDataCenterId());
        if (template == null) {
            throw new CloudRuntimeException("No template is set for the " + server.flavor + " flavour in this zone");
        }
        Long userId = CallContext.current().getCallingUserId();
        Account owner = smbAccountMgr.getActiveAccountById(sharedFS.getAccountId());

        UserVm vm = deployGatewayVm(sharedFS, server, owner, template, networkId, diskOfferingId, size, minIops, maxIops);
        // From here a failure leaves the shared filesystem in Error with no VM id, so nothing would ever remove the gateway: remove it now.
        try {
            placeInGatewayPool(vm, sharedFS.getDataCenterId(), server.id, userId);
            VolumeVO dataVol = null;
            for (VolumeVO vol : smbVolumeDao.findByInstance(vm.getId())) {
                vol.setName(SharedFS.SharedFSVmNamePrefix + "-" + vol.getName());
                smbVolumeDao.update(vol.getId(), vol);
                if (vol.getVolumeType() == Volume.Type.DATADISK) {
                    dataVol = vol;
                }
            }
            if (dataVol == null) {
                throw new CloudRuntimeException("The gateway VM has no data disk");
            }
            dataVol = attachDataDiskIfAllocated(vm.getId(), dataVol);
            history.record(server.id, null, "SERVER.DEPLOY", "Gateway VM deployed (flavour " + server.flavor + ")", userId);
            try {
                agent.run(server.id, "bootstrap", "{\"flavor\":\"" + server.flavor + "\"}", userId, null, job -> agent.bootstrap(server, vm.getId()));
                history.record(server.id, null, "SERVER.BOOTSTRAP", "Agent installed and desired state applied", userId);
            } catch (RuntimeException e) {
                history.record(server.id, null, "SERVER.BOOTSTRAP.FAILED", "Bootstrap failed: " + e.getMessage(), userId);
                throw e;
            }
            return new Pair<>(dataVol.getId(), vm.getId());
        } catch (RuntimeException e) {
            expungeGateway(vm.getId());
            throw e;
        }
    }

    /**
     * Puts the gateway into the zone's dedicated Proxmox pool ({@code fileshares.gateway.pool}) through the extension's {@code setpool} action,
     * before any guest-agent call. The guest-agent privileges of the extension's token are granted only on that pool's ACL, so Proxmox itself
     * refuses guest file writes and execs on any VM outside it, and the extension checks the pool too. Blank: no pool is set.
     */
    void placeInGatewayPool(UserVm vm, long zoneId, long serverId, Long userId) {
        String pool = StringUtils.trimToEmpty(FileSharesConfig.GatewayPool.valueIn(zoneId));
        if (pool.isEmpty()) {
            return;
        }
        Answer answer = smbExtensionsManager.setInstancePool(vm, pool, false);
        if (answer == null || !answer.getResult()) {
            String why = answer == null ? "no answer" : StringUtils.abbreviate(StringUtils.defaultString(answer.getDetails()), 300);
            history.record(serverId, null, "SERVER.POOL.FAILED", "The gateway VM could not be put into the Proxmox pool " + pool + ": " + why, userId);
            throw new CloudRuntimeException("The gateway VM could not be put into the Proxmox pool " + pool + ": " + why);
        }
        history.record(serverId, null, "SERVER.POOL", "Gateway VM placed in the Proxmox pool " + pool, userId);
    }

    /**
     * On External (Proxmox) the extension creates only the root disk at deployment, so the data disk given at deploy stays Allocated with no
     * pool (found in the P3 lab). Attach it through the stock attach path, which creates it on the disk offering's pool and hot-adds it to the
     * guest (extension adddisk); its create usage event and resource count were already recorded at allocation. Runs before the bootstrap,
     * which formats the blank data disk.
     */
    VolumeVO attachDataDiskIfAllocated(long vmId, VolumeVO dataVol) {
        if (dataVol.getState() != Volume.State.Allocated) {
            return dataVol;
        }
        dataVol.setInstanceId(null);
        dataVol.setDeviceId(null);
        smbVolumeDao.update(dataVol.getId(), dataVol);
        smbVolumeApiService.attachVolumeToVM(vmId, dataVol.getId(), null, true, false);
        VolumeVO attached = smbVolumeDao.findById(dataVol.getId());
        if (attached == null || attached.getState() != Volume.State.Ready || attached.getInstanceId() == null || attached.getInstanceId() != vmId) {
            throw new CloudRuntimeException("The data disk of the gateway VM could not be attached");
        }
        return attached;
    }

    /** Package-private: a seam for tests. */
    UserVm deployGatewayVm(SharedFS sharedFS, FileServer server, Account owner, VMTemplateVO template, Long networkId, Long diskOfferingId, Long size,
            Long minIops, Long maxIops) throws ResourceUnavailableException, InsufficientCapacityException, ResourceAllocationException, OperationTimedoutException {
        ServiceOffering serviceOffering = smbServiceOfferingDao.findById(sharedFS.getServiceOfferingId());
        DataCenter zone = smbDataCenterDao.findById(sharedFS.getDataCenterId());
        NetworkVO network = smbNetworkDao.findById(networkId);
        // On L2 networks CloudStack has no DHCP: the agent configures the address. Elsewhere CloudStack hands the address out.
        Network.IpAddresses addrs = new Network.IpAddresses(network != null && network.getGuestType() == Network.GuestType.L2 ? null : server.staticIp, null);
        Map<String, String> customParameterMap = new HashMap<>();
        if (minIops != null) {
            customParameterMap.put("minIopsDo", minIops.toString());
            customParameterMap.put("maxIopsDo", maxIops.toString());
        }
        LaunchPermissionVO existing = launchPermissionDao.findByTemplateAndAccount(template.getId(), owner.getId());
        if (existing == null) {
            launchPermissionDao.persist(new LaunchPermissionVO(template.getId(), owner.getId()));
        }
        CallContext vmContext = CallContext.register(CallContext.current(), ApiCommandResourceType.VirtualMachine);
        UserVm vm = null;
        try {
            vm = userVmService.createAdvancedVirtualMachine(zone, serviceOffering, template, List.of(networkId), owner, server.hostname, sharedFS.getName(),
                    diskOfferingId, size, null, null, Hypervisor.HypervisorType.External, BaseCmd.HTTPMethod.POST, null,
                    null, null, new ArrayList<String>(), null, addrs, null, null, null,
                    customParameterMap, null, null, null, null,
                    true, UserVmManager.SHAREDFSVM, null, null, null, null);
            vmContext.setEventResourceId(vm.getId());
            userVmService.startVirtualMachine(vm, null);
            // Re-read: the object from create has no host yet, and extension actions (setpool) find the host from it (lab, 2 Dec 2026).
            UserVm started = userVmService.getUserVm(vm.getId());
            return started != null ? started : vm;
        } catch (InsufficientCapacityException | ResourceUnavailableException | RuntimeException e) {
            if (vm != null) {
                expungeGateway(vm.getId());
            }
            throw e;
        } finally {
            CallContext.unregister();
        }
    }

    void expungeGateway(long vmId) {
        try {
            // destroyVm(expunge=true) only marks the VM Expunging; the stock storage VM lifecycle then expunges it itself, and so must we, or the
            // gateway waits for the expunge scavenger (expunge.interval, a day by default) with its Proxmox VM still there (lab, 2 Dec 2026).
            userVmService.destroyVm(vmId, true);
            UserVm vm = userVmService.getUserVm(vmId);
            if (vm instanceof UserVmVO && !userVmManager.expunge((UserVmVO) vm)) {
                logger.warn("Could not expunge the gateway VM {} after a failed deployment; the expunge scavenger will retry", vmId);
            }
        } catch (Exception e) {
            logger.warn("Could not remove the gateway VM {} after a failed deployment: {}", vmId, e.getMessage());
        }
    }

    @Override
    public void startSharedFS(SharedFS sharedFS) throws OperationTimedoutException, ResourceUnavailableException, InsufficientCapacityException {
        super.startSharedFS(sharedFS);
        service.resyncAsync(sharedFS.getId());
    }
}
