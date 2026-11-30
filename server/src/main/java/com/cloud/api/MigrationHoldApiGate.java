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
package com.cloud.api;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.BaseListCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.BackupResponse;
import org.apache.cloudstack.api.response.NicSecondaryIpResponse;
import org.apache.cloudstack.api.response.NicResponse;
import org.apache.cloudstack.api.response.SnapshotResponse;
import org.apache.cloudstack.api.response.UserVmResponse;
import org.apache.cloudstack.api.response.VMSnapshotResponse;
import org.apache.cloudstack.api.response.VolumeResponse;
import org.apache.cloudstack.backup.Backup;

import com.cloud.exception.InvalidParameterValueException;
import com.cloud.storage.Snapshot;
import com.cloud.storage.Volume;
import com.cloud.utils.db.EntityManager;
import com.cloud.vm.MigrationHoldGuard;
import com.cloud.vm.MigrationHoldOwnerCmd;
import com.cloud.vm.MigrationHoldService;
import com.cloud.vm.Nic;
import com.cloud.vm.NicSecondaryIp;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.snapshot.VMSnapshot;

/**
 * Refuses an API command that writes an External VM (or its volume, NIC, snapshot or backup) while the VM is under
 * a migration hold. It runs at submit time and again when a queued or replayed job executes, because both go
 * through {@link ApiDispatcher#dispatch}. The VM is found from the command's own typed entity parameters, so no
 * request value (job id, detail) can name a different VM than the one the command acts on.
 */
final class MigrationHoldApiGate {
    private static final String[] READ_PREFIXES = {"list", "get", "query", "find"};

    private MigrationHoldApiGate() {
    }

    static boolean isRead(BaseCmd cmd) {
        if (cmd instanceof BaseListCmd) {
            return true;
        }
        APICommand api = cmd.getClass().getAnnotation(APICommand.class);
        if (api == null) {
            return false; // an unannotated command is not known to be a read
        }
        for (String prefix : READ_PREFIXES) {
            if (api.name().startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    static void check(MigrationHoldService holds, EntityManager entities, BaseCmd cmd) {
        if (holds == null || cmd instanceof MigrationHoldOwnerCmd || isRead(cmd)) {
            return;
        }
        for (Long vmId : vmIds(entities, cmd)) {
            VirtualMachine vm = entities.findById(VirtualMachine.class, vmId);
            if (MigrationHoldGuard.isHeld(holds, vm)) {
                throw new InvalidParameterValueException("The command was rejected: " + MigrationHoldGuard.MESSAGE);
            }
        }
    }

    /** The ids of the VMs the command's typed entity parameters point at, directly or through a volume, snapshot, NIC, secondary IP or backup. */
    static Set<Long> vmIds(EntityManager entities, BaseCmd cmd) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Class<?> type = cmd.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                Parameter parameter = field.getAnnotation(Parameter.class);
                if (parameter == null || parameter.entityType() == null) {
                    continue;
                }
                Object value;
                try {
                    field.setAccessible(true);
                    value = field.get(cmd);
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("cannot read " + field, e);
                }
                if (value == null) {
                    continue;
                }
                Collection<?> values = value instanceof Collection ? (Collection<?>) value : java.util.List.of(value);
                for (Class<?> entityType : parameter.entityType()) {
                    for (Object v : values) {
                        if (v instanceof Long) {
                            Long vmId = vmOf(entities, entityType, (Long) v);
                            if (vmId != null) {
                                ids.add(vmId);
                            }
                        }
                    }
                }
            }
        }
        return ids;
    }

    private static Long vmOf(EntityManager entities, Class<?> entityType, long id) {
        if (UserVmResponse.class.isAssignableFrom(entityType)) {
            return id;
        }
        if (VolumeResponse.class.isAssignableFrom(entityType)) {
            Volume volume = entities.findById(Volume.class, id);
            return volume == null ? null : volume.getInstanceId();
        }
        if (SnapshotResponse.class.isAssignableFrom(entityType)) {
            Snapshot snapshot = entities.findById(Snapshot.class, id);
            Volume volume = snapshot == null ? null : entities.findById(Volume.class, snapshot.getVolumeId());
            return volume == null ? null : volume.getInstanceId();
        }
        if (VMSnapshotResponse.class.isAssignableFrom(entityType)) {
            VMSnapshot snapshot = entities.findById(VMSnapshot.class, id);
            return snapshot == null ? null : snapshot.getVmId();
        }
        if (NicResponse.class.isAssignableFrom(entityType)) {
            Nic nic = entities.findById(Nic.class, id);
            return nic == null ? null : nic.getInstanceId();
        }
        if (NicSecondaryIpResponse.class.isAssignableFrom(entityType)) {
            NicSecondaryIp ip = entities.findById(NicSecondaryIp.class, id);
            return ip == null ? null : ip.getVmId();
        }
        if (BackupResponse.class.isAssignableFrom(entityType)) {
            Backup backup = entities.findById(Backup.class, id);
            return backup == null ? null : backup.getVmId();
        }
        return null;
    }
}
