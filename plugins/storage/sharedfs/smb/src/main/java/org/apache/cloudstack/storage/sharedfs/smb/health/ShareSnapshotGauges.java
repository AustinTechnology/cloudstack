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
package org.apache.cloudstack.storage.sharedfs.smb.health;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.storage.sharedfs.smb.shares.FileShare;
import org.apache.cloudstack.storage.sharedfs.smb.shares.ShareStatus;
import org.apache.cloudstack.storage.sharedfs.smb.shares.ShareStore;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.SnapshotStore;

/**
 * Integration of the shares and snapshots lanes into {@code /metrics} (DESIGN 9.4): per share {@code fileshares_share_used_bytes} and
 * {@code fileshares_share_quota_bytes} from the last stored status, per server {@code fileshares_snapshot_last_success_timestamp}. Two indexed
 * reads per server, no guest call. The "two failed scheduled snapshots" alert is raised by the snapshots engine itself.
 */
public class ShareSnapshotGauges implements HealthContributor {
    @Inject
    private ShareStore shareStore;
    @Inject
    private SnapshotStore snapshotStore;

    public ShareSnapshotGauges() {
    }

    ShareSnapshotGauges(ShareStore shareStore, SnapshotStore snapshotStore) {
        this.shareStore = shareStore;
        this.snapshotStore = snapshotStore;
    }

    @Override
    public List<Gauge> gauges(HealthTarget target) {
        List<Gauge> out = new ArrayList<>();
        ShareStatus status = ShareStatus.parse(target.lastStatusJson);
        for (FileShare s : shareStore.listForServer(target.id)) {
            if (!FileShare.READY.equals(s.state)) {
                continue;
            }
            ShareStatus.Entry e = status.get(s.name);
            if (e != null && e.usedBytes != null) {
                out.add(new Gauge("fileshares_share_used_bytes", e.usedBytes, "share", s.uuid, "share_name", s.name));
            }
            Long quota = e != null && e.quotaBytes != null ? e.quotaBytes : s.quotaBytes;
            if (quota != null && quota > 0) {
                out.add(new Gauge("fileshares_share_quota_bytes", quota, "share", s.uuid, "share_name", s.name));
            }
        }
        Instant last = snapshotStore.lastSuccess(target.id);
        if (last != null) {
            out.add(new Gauge("fileshares_snapshot_last_success_timestamp", last.getEpochSecond()));
        }
        return out;
    }
}
