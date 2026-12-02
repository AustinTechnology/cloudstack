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
package org.apache.cloudstack.recoverylabs.restore;

import org.apache.cloudstack.recoverylabs.spi.RestoreDriver;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.BackupPlatform;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.TargetKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.LabVmRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.Readiness;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreHandle;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestorePointRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreRequest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RestoreStatus;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.RlValues.VmSpec;
import org.springframework.core.Ordered;

/**
 * {@code kvm-publish}: REST {@code dataIntegration/publish} (FUSE) to a Linux helper, {@code qemu-img convert} into {@code rbd:<lab pool>/rl-...}, then a blank CloudStack
 * VM in the {@code RecoveryLabs} account whose root volume is replaced (DESIGN 5.1, open items W1-W3).
 * It is registered so the key is known, but {@code supports()} is false until the lab proof (phase 1c): the engine never selects it and every other method
 * refuses, so nothing can reach the unproven path.
 */
public class KvmPublishCopy implements RestoreDriver, Ordered {
    public static final String KEY = "kvm-publish";

    @Override
    public String key() {
        return KEY;
    }

    @Override
    public boolean supports(SourceKind source, TargetKind target, BackupPlatform platform) {
        return false;
    }

    @Override
    public Readiness ready(SourceRef source, TargetRef target) {
        return Readiness.notReady("KvmPublishCopy is phase 1c and not proven in the lab yet");
    }

    private static UnsupportedOperationException notProven() {
        return new UnsupportedOperationException("KvmPublishCopy is phase 1c and not proven in the lab yet");
    }

    @Override
    public RestorePointRef resolve(SourceRef source, VmSpec vm, String policy) {
        throw notProven();
    }

    @Override
    public RestoreHandle start(RestoreRequest request) {
        throw notProven();
    }

    @Override
    public RestoreStatus poll(RestoreHandle handle) {
        throw notProven();
    }

    @Override
    public void powerOn(RestoreHandle handle) {
        throw notProven();
    }

    @Override
    public boolean heartbeat(RestoreHandle handle) {
        throw notProven();
    }

    @Override
    public void teardown(RestoreHandle handle) {
        // nothing is ever created, so there is nothing to tear down
    }

    @Override
    public LabVmRef vm(RestoreHandle handle) {
        throw notProven();
    }

    @Override
    public int getOrder() {
        return 900;
    }
}
