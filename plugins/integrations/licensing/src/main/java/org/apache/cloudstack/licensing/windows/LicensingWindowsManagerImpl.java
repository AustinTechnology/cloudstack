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
package org.apache.cloudstack.licensing.windows;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.licensing.assign.FrozenGuard;
import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.core.LicensingAccess;
import org.apache.cloudstack.licensing.spi.OsClassification;
import org.apache.cloudstack.licensing.windows.api.command.ListSplaHostsCmd;
import org.apache.cloudstack.licensing.windows.api.command.ListSplaVmsCmd;
import org.apache.cloudstack.licensing.windows.api.command.UpdateSplaHostCmd;
import org.apache.cloudstack.licensing.windows.api.command.UpdateSplaVmClassCmd;
import org.apache.cloudstack.licensing.windows.api.response.SplaHostResponse;
import org.apache.cloudstack.licensing.windows.api.response.SplaVmClassResponse;
import org.apache.cloudstack.licensing.windows.api.response.SplaVmResponse;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.host.Host;
import com.cloud.host.HostVO;
import com.cloud.host.dao.HostDao;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.dao.VMInstanceDao;

/**
 * The windows lane manager (DESIGN 4.2 to 4.4, 11, 12): the Instances and Hosts views and the two dated writes, the VM OS-class override and the host
 * profile. Writes are root-admin only, refused on a day inside a final period, recorded as an event and in History, and applied to the days already sampled.
 * A Domain Admin or User may read their own VMs only when {@code licensing.customer.view.enabled} is true for the domain.
 */
public class LicensingWindowsManagerImpl extends ManagerBase implements LicensingWindowsService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(LicensingWindowsManagerImpl.class);
    static final Set<String> OVERRIDE_CLASSES = new HashSet<>(Arrays.asList(OsClassification.WINDOWS_SERVER, OsClassification.WINDOWS_DESKTOP, OsClassification.LINUX,
            OsClassification.OTHER));
    static final Set<String> EDITIONS = new HashSet<>(Arrays.asList("none", "std", "dc"));
    static final int MAX_SOCKETS = 16;
    static final int MAX_CORES_PER_SOCKET = 256;

    @Inject
    private WindowsViews views;
    @Inject
    private VmClassStore classes;
    @Inject
    private HostProfileStore profiles;
    @Inject
    private WindowsReevaluator reevaluator;
    @Inject
    private WindowsAlertScheduler alertScheduler;
    @Inject
    private FrozenGuard guard;
    @Inject
    private HistoryService history;
    @Inject
    private LicensingAccess access;
    @Inject
    private VMInstanceDao vmDao;
    @Inject
    private DomainDao domainDao;
    @Inject
    private HostDao hostDao;

    @Override
    public boolean start() {
        alertScheduler.start();
        return true;
    }

    @Override
    public boolean stop() {
        alertScheduler.stop();
        return true;
    }

    // ---------------------------------------------------------------- Instances

    @Override
    public List<SplaVmResponse> listVms(String vmId, String domainId, String osClass, String keyword) {
        boolean admin = access.isRootAdmin();
        Set<Long> domains = readableDomains(domainId);
        if (vmId != null && !admin) {
            VMInstanceVO vm = vmDao.findByUuid(vmId);
            if (vm == null) {
                return new ArrayList<>();
            }
            access.requireRead(vm.getDomainId());
        }
        return views.vms(domains, vmId, osClass, keyword, admin);
    }

    @Override
    public SplaVmClassResponse updateVmClass(String vmId, String osClass, boolean clear, String reason, String validFrom, String validTo) {
        access.requireAdmin();
        VMInstanceVO vm = vmDao.findByUuid(vmId);
        if (vm == null || vm.getType() != VirtualMachine.Type.User) {
            throw refuse("Unknown VM " + vmId);
        }
        LocalDate from = validFrom == null ? guard.today() : date(validFrom, "validfrom");
        Long user = access.callerUserId();
        SplaVmClassResponse r = new SplaVmClassResponse();
        r.setVmId(vm.getUuid());
        r.setVmName(vm.getHostName());
        WindowsReevaluator.Result done;
        if (clear) {
            if (osClass != null || validTo != null) {
                throw refuse("clear takes no osclass or validto");
            }
            guard.requireOpen(from, null, "Clearing this override");
            done = reevaluator.locked(() -> {
                if (classes.clear(vm.getId(), from, user) == 0) {
                    throw refuse("This VM has no class override from " + from + " on");
                }
                return reevaluator.reclassify(vm.getId(), from);
            });
            r.setCleared(true);
            r.setValidFrom(from.toString());
            history.record("vmclass", vm.getUuid(), "SPLA.VMCLASS.CLEAR", "Cleared the OS class override from " + from, user);
            event("SPLA.VMCLASS.CLEAR", "Cleared the licensing OS class override of " + vm.getHostName() + " from " + from);
        } else {
            if (osClass == null || !OVERRIDE_CLASSES.contains(osClass)) {
                throw refuse("osclass must be one of " + new java.util.TreeSet<>(OVERRIDE_CLASSES));
            }
            if (reason == null || reason.trim().isEmpty()) {
                throw refuse("An override needs a reason");
            }
            LocalDate to = validTo == null ? null : date(validTo, "validto");
            if (to != null && !to.isAfter(from)) {
                throw refuse("validto must be after validfrom");
            }
            guard.requireOpen(from, to == null ? null : to.minusDays(1), "This class override");
            OsOverride[] set = new OsOverride[1];
            done = reevaluator.locked(() -> {
                set[0] = classes.set(vm.getId(), osClass, reason.trim(), from, to, user);
                return reevaluator.reclassify(vm.getId(), from);
            });
            r.setOsClass(osClass);
            r.setReason(set[0].reason);
            r.setValidFrom(from.toString());
            r.setValidTo(set[0].validTo == null ? null : set[0].validTo.toString());
            r.setCleared(false);
            String what = "Set the OS class of " + vm.getHostName() + " to " + osClass + " from " + from + ": " + set[0].reason;
            history.record("vmclass", vm.getUuid(), "SPLA.VMCLASS.SET", what, user);
            event("SPLA.VMCLASS.SET", what);
        }
        r.setReclassifiedDays(done.reclassified);
        r.setReevaluatedDays(done.evaluated);
        r.setSkippedDays(done.skipped);
        return r;
    }

    // ---------------------------------------------------------------- Hosts

    @Override
    public List<SplaHostResponse> listHosts(String hostId, String keyword, boolean unprofiledOnly) {
        access.requireAdmin();
        return views.hosts(hostId, keyword, unprofiledOnly);
    }

    @Override
    public SplaHostResponse updateHost(String hostId, Integer sockets, Integer coresPerSocket, String edition, String note, String validFrom) {
        access.requireAdmin();
        HostVO host = hostDao.findByUuid(hostId);
        if (host == null || host.getType() != Host.Type.Routing) {
            throw refuse("Unknown host " + hostId);
        }
        if (sockets == null || sockets < 1 || sockets > MAX_SOCKETS) {
            throw refuse("sockets must be 1 to " + MAX_SOCKETS);
        }
        if (coresPerSocket == null || coresPerSocket < 1 || coresPerSocket > MAX_CORES_PER_SOCKET) {
            throw refuse("corespersocket must be 1 to " + MAX_CORES_PER_SOCKET);
        }
        String ed = edition == null ? "none" : edition;
        if (!EDITIONS.contains(ed)) {
            throw refuse("edition must be none, std or dc");
        }
        LocalDate from = validFrom == null ? guard.today() : date(validFrom, "validfrom");
        guard.requireOpen(from, null, "This host profile");
        Long user = access.callerUserId();
        HostProfile[] set = new HostProfile[1];
        WindowsReevaluator.Result done = reevaluator.locked(() -> {
            set[0] = profiles.set(host.getId(), sockets, coresPerSocket, ed, note, from, user);
            return reevaluator.reevaluateFrom(from);
        });
        String what = "Host " + host.getName() + ": " + sockets + " sockets x " + coresPerSocket + " cores, edition " + ed + ", from " + from;
        history.record("host", host.getUuid(), "SPLA.HOST.UPDATE", what, user);
        event("SPLA.HOST.UPDATE", what);
        List<SplaHostResponse> one = views.hosts(host.getUuid(), null, false);
        SplaHostResponse r = one.isEmpty() ? new SplaHostResponse() : one.get(0);
        r.setReevaluatedDays(done.evaluated);
        r.setSkippedDays(done.skipped);
        return r;
    }

    // ---------------------------------------------------------------- helpers

    /** The domains the caller may read, or null for every domain (root admin with no filter). Same rule as the core views. */
    private Set<Long> readableDomains(String domainUuid) {
        if (domainUuid != null) {
            Domain d = domainDao.findByUuid(domainUuid);
            if (d == null) {
                throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Unknown domain " + domainUuid);
            }
            access.requireRead(d.getId());
            Set<Long> one = new LinkedHashSet<>();
            one.add(d.getId());
            return one;
        }
        if (access.isRootAdmin()) {
            return null;
        }
        Set<Long> out = new LinkedHashSet<>();
        for (Long id : domainDao.getDomainAndChildrenIds(access.callerDomainId())) {
            if (access.mayRead(id)) {
                out.add(id);
            }
        }
        if (out.isEmpty()) {
            throw refuse("Licence usage is not enabled for your domain");
        }
        return out;
    }

    private static LocalDate date(String s, String field) {
        try {
            return LocalDate.parse(s.trim());
        } catch (RuntimeException e) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, field + " must be a GMT day, yyyy-MM-dd");
        }
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(access.callerUserId(), org.apache.cloudstack.context.CallContext.current().getCallingAccount().getId(), EventVO.LEVEL_INFO,
                    type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListSplaVmsCmd.class);
        cmds.add(UpdateSplaVmClassCmd.class);
        cmds.add(ListSplaHostsCmd.class);
        cmds.add(UpdateSplaHostCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return LicensingWindowsService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return WindowsConfig.all();
    }
}
