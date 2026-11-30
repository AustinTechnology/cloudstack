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
package org.apache.cloudstack.voice.pbx;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.context.CallContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.storage.VMTemplateDetailVO;
import com.cloud.storage.dao.VMTemplateDetailsDao;
import com.cloud.user.AccountManager;
import com.cloud.utils.exception.CloudRuntimeException;
import com.cloud.vm.NicVO;
import com.cloud.vm.UserVmService;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.dao.NicDao;
import com.cloud.vm.dao.VMInstanceDao;

/** {@link VmGateway} over CloudStack's own DAOs and {@code UserVmService}. */
public class CloudStackVmGateway implements VmGateway {
    private static final Logger LOG = LogManager.getLogger(CloudStackVmGateway.class);
    /** The template detail an administrator sets once on the PSE templates (DESIGN 7.2). */
    public static final String TEMPLATE_DETAIL = "voice.pbx.template";
    public static final String TEMPLATE_DETAIL_VALUE = "yeastar_pse";

    @Inject
    private VMInstanceDao vmDao;
    @Inject
    private VMTemplateDetailsDao templateDetailsDao;
    @Inject
    private NicDao nicDao;
    @Inject
    private UserVmService userVmService;
    @Inject
    private AccountManager accountManager;

    private Vm map(VMInstanceVO v) {
        Vm out = new Vm();
        out.uuid = v.getUuid();
        out.name = v.getHostName();
        out.state = v.getState() == null ? null : v.getState().name();
        out.created = v.getCreated() == null ? null : v.getCreated().toInstant();
        NicVO nic = nicDao.findDefaultNicForVM(v.getId());
        out.ipAddress = nic == null ? null : nic.getIPv4Address();
        return out;
    }

    @Override
    public Vm find(String vmUuid) {
        VMInstanceVO v = vmDao.findByUuid(vmUuid);
        return v == null || v.getRemoved() != null || v.getState() == VirtualMachine.State.Expunging ? null : map(v);
    }

    @Override
    public List<Vm> untrackedPseVms(Instant since, Set<String> trackedVmUuids) {
        List<Vm> out = new ArrayList<>();
        if (since == null) {
            return out;
        }
        for (VMTemplateDetailVO d : templateDetailsDao.findDetails(TEMPLATE_DETAIL, TEMPLATE_DETAIL_VALUE, null)) {
            for (VMInstanceVO v : vmDao.listNonExpungedByTemplate(d.getResourceId())) {
                if (v.getType() != VirtualMachine.Type.User || v.getState() != VirtualMachine.State.Running || v.getCreated() == null
                        || v.getCreated().toInstant().isBefore(since) || trackedVmUuids.contains(v.getUuid())) {
                    continue;
                }
                out.add(map(v));
            }
        }
        return out;
    }

    @Override
    public void stop(String vmUuid) {
        VMInstanceVO v = vmDao.findByUuid(vmUuid);
        if (v == null) {
            throw new CloudRuntimeException("VM " + vmUuid + " no longer exists");
        }
        CallContext.register(accountManager.getSystemUser(), accountManager.getSystemAccount());
        try {
            userVmService.stopVirtualMachine(v.getId(), false);
        } catch (com.cloud.exception.ConcurrentOperationException e) {
            throw new CloudRuntimeException("Could not stop VM " + vmUuid + ": " + e.getMessage(), e);
        } finally {
            CallContext.unregister();
            LOG.debug("Setup-wizard watchdog stop attempted for VM {}", vmUuid);
        }
    }
}
