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

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.spi.ResourceReaper;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.ResourceRow;

/**
 * The restore lane's {@link ResourceReaper} for the kinds the table of DESIGN 4.6 gives it: {@code veeam_ir_session}, {@code veeam_restore_session},
 * {@code veeam_publish}, {@code pve_vm} and {@code rbd_image}. The row's {@code ext_ref} says what to delete ({@link ExtRef}); each delete is read back
 * and "already gone" is true.
 */
public class RestoreReaper implements ResourceReaper {
    @Inject
    private RestoreCleanup cleanup;

    public RestoreReaper() {
    }

    public RestoreReaper(RestoreCleanup cleanup) {
        this.cleanup = cleanup;
    }

    @Override
    public boolean handles(ResourceKind kind) {
        return kind == ResourceKind.VEEAM_IR_SESSION || kind == ResourceKind.VEEAM_RESTORE_SESSION || kind == ResourceKind.VEEAM_PUBLISH
                || kind == ResourceKind.PVE_VM || kind == ResourceKind.RBD_IMAGE;
    }

    @Override
    public boolean delete(ResourceRow row) {
        return delete(row.kind, row.extRef);
    }

    /** Also the purge path of the orphan scanner. @throws IllegalArgumentException for a reference this lane did not write */
    public boolean delete(String kind, String extRef) {
        ExtRef r = ExtRef.parse(extRef);
        if (r == null) {
            throw new IllegalArgumentException("Unknown ext_ref " + extRef + " for " + kind);
        }
        switch (r.scheme) {
            case "pve":
                return cleanup.destroyVm(r.id(), Integer.parseInt(r.parts[1]));
            case "irs":
                return cleanup.stopIr(r.id(), r.parts[1]);
            case "ir":
                return cleanup.stopByName(r.id(), r.parts[1]);
            case "rss":
                return cleanup.stopRestore(r.id(), r.parts[1]);
            case "rs":
                return cleanup.stopByName(r.id(), r.parts[1]);
            case "pub":
                return cleanup.unpublish(r.id(), r.parts[1]);
            case "rbd": {
                String[] rest = r.parts[1].split(":", 3);
                if (rest.length != 3) {
                    throw new IllegalArgumentException("Unknown ext_ref " + extRef);
                }
                return cleanup.deleteVolume(r.id(), rest[0], rest[1], rest[2]);
            }
            default:
                throw new IllegalArgumentException("Unknown ext_ref " + extRef + " for " + kind);
        }
    }
}
