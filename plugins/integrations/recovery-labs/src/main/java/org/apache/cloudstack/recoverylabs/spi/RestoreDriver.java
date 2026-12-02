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
package org.apache.cloudstack.recoverylabs.spi;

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

/**
 * Restore lane. A driver restores one backed-up VM into a target, powered off and with its NICs disconnected, and later destroys it. Keys:
 * {@code pve-ir}, {@code pve-newvm}, {@code kvm-ovirt}, {@code kvm-publish}, {@code lab-clone}. The engine picks the first registered driver whose
 * {@code supports} is true and whose {@code ready} is ready. A driver records every external thing it creates through {@code ResourceLog}
 * (intend, call, created) and marks it deleted only after reading the delete back.
 */
public interface RestoreDriver {
    String key();

    boolean supports(SourceKind source, TargetKind target, BackupPlatform platform);

    Readiness ready(SourceRef source, TargetRef target);

    /** The restore point to use for the policy ({@code latest}, {@code latest_older_than:<h>}, {@code fixed:<id>}); null when the object has none. */
    RestorePointRef resolve(SourceRef source, VmSpec vm, String policy);

    /** Starts the restore. The VM must stay powered off with disconnected NICs. */
    RestoreHandle start(RestoreRequest request);

    RestoreStatus poll(RestoreHandle handle);

    /** Powers the (now isolated) lab VM on. Called only after {@code LabNetwork.verifyIsolated} passed. */
    void powerOn(RestoreHandle handle);

    /** True when the guest agent answers (the {@code heartbeat} check). */
    boolean heartbeat(RestoreHandle handle);

    /** Idempotent. For Instant Recovery: stop the session, never migrate. */
    void teardown(RestoreHandle handle);

    LabVmRef vm(RestoreHandle handle);
}
