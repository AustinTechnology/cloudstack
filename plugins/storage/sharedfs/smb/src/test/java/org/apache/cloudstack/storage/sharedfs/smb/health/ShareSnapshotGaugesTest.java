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

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

import org.apache.cloudstack.storage.sharedfs.smb.shares.FileShare;
import org.apache.cloudstack.storage.sharedfs.smb.shares.ShareStore;
import org.apache.cloudstack.storage.sharedfs.smb.snapshots.SnapshotStore;
import org.junit.Test;

public class ShareSnapshotGaugesTest {
    private static FileShare share(String uuid, String name, String state, Long quota) {
        FileShare s = new FileShare();
        s.uuid = uuid;
        s.name = name;
        s.state = state;
        s.quotaBytes = quota;
        return s;
    }

    @Test
    public void readySharesGetUsedAndQuotaGaugesAndTheServerItsLastSnapshot() {
        ShareStore shares = mock(ShareStore.class);
        SnapshotStore snaps = mock(SnapshotStore.class);
        when(shares.listForServer(7)).thenReturn(List.of(share("u1", "Finance", FileShare.READY, 1000L), share("u2", "Scratch", FileShare.READY, null),
                share("u3", "Gone", FileShare.DELETING, 5L)));
        when(snaps.lastSuccess(7)).thenReturn(Instant.ofEpochSecond(1796000000L));
        HealthTarget t = new HealthTarget();
        t.id = 7;
        t.lastStatusJson = "{\"shares\":[{\"name\":\"finance\",\"state\":\"ok\",\"usedBytes\":400,\"quotaBytes\":1000},"
                + "{\"name\":\"Scratch\",\"state\":\"ok\",\"usedBytes\":12},{\"name\":\"Gone\",\"state\":\"ok\",\"usedBytes\":1}]}";
        List<String> lines = new ShareSnapshotGauges(shares, snaps).gauges(t).stream()
                .map(g -> g.name + String.join(",", g.labels) + "=" + (long) g.value).collect(Collectors.toList());
        assertEquals(List.of("fileshares_share_used_bytesshare,u1,share_name,Finance=400", "fileshares_share_quota_bytesshare,u1,share_name,Finance=1000",
                "fileshares_share_used_bytesshare,u2,share_name,Scratch=12", "fileshares_snapshot_last_success_timestamp=1796000000"), lines);
    }

    @Test
    public void noStatusAndNoSnapshotGivesOnlyTheStoredQuota() {
        ShareStore shares = mock(ShareStore.class);
        SnapshotStore snaps = mock(SnapshotStore.class);
        when(shares.listForServer(7)).thenReturn(List.of(share("u1", "Finance", FileShare.READY, 1000L)));
        HealthTarget t = new HealthTarget();
        t.id = 7;
        assertEquals(1, new ShareSnapshotGauges(shares, snaps).gauges(t).size());
    }
}
