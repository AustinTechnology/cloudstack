<!--
Licensed to the Apache Software Foundation (ASF) under one
or more contributor license agreements.  See the NOTICE file
distributed with this work for additional information
regarding copyright ownership.  The ASF licenses this file
to you under the Apache License, Version 2.0 (the
"License"); you may not use this file except in compliance
with the License.  You may obtain a copy of the License at

  http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing,
software distributed under the License is distributed on an
"AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
KIND, either express or implied.  See the License for the
specific language governing permissions and limitations
under the License.
-->

# Ceph device-class capacity (dashboard Storage card)

Read-only. Every `ceph.capacity.collector.interval` seconds (default 300) the management server reads, for each zone
with Ceph mgr URLs configured:

- from the Ceph Dashboard REST API (active mgr): pools (`/api/pool`: type, size, CRUSH rule, EC profile),
  EC profiles (`/api/erasure_code_profile`) and CRUSH rules (`/api/crush_rule`, v2.0 on Tentacle);
- from the mgr Prometheus module (active mgr): `ceph_cluster_by_class_total_bytes` / `_total_used_raw_bytes` and the
  per-pool `ceph_pool_stored` / `ceph_pool_bytes_used` / `ceph_pool_max_avail` (these equal `ceph df`; the
  Dashboard's `/api/pool?stats=true` figures lagged `ceph df` by several TiB on a busy pool, so they are not used).

`listCephCapacity [zoneid] [refresh=true]` (admin only) combines that snapshot with the zone's primary storage pools:

- per device class (from the CRUSH rule's `take <root>~<class>` step, else the EC profile's `crush-device-class`):
  raw used / raw total, and **committed** = Σ over CloudStack data pools on the class of
  max(provisioned × factor, raw used) + raw used by every other Ceph pool on the class (RGW, CephFS, `.meta`, …);
- factor = replicated `size`, or (k+m)/k for erasure coding;
- a CloudStack pool's Ceph data pool is its `rbd_default_data_pool` detail (KVM EC registrations on `.meta`), the
  data pool in its `externalBacking` (`rbd/<pool>/<data pool>/`, External pools) or its path; registrations of the
  same data pool are summed (provisioned = `listStoragePools` `disksizeallocated`);
- non-Ceph zone/cluster pools get their own rows (used / total / allocated), except the names in
  `storage.dashboard.excluded.pools` (default `ext-qnap-nfs`). Host-scope (local) pools are left to the stock
  Local storage row.

Nothing changes the allocator, `listCapacity` or the agents. The UI's Storage card shows the Ceph rows instead of the
primary storage used/allocated rows when `listCephCapacity` returns data; Local, Secondary and Backup storage rows
stay; Object storage is no longer shown.

## Settings (zone scope unless noted)

| Key | Example |
|---|---|
| `ceph.capacity.dashboard.urls` | `https://10.172.0.31:8443,https://10.172.0.99:8443,https://10.172.0.61:8443` |
| `ceph.capacity.prometheus.urls` | `http://10.172.0.31:9283,http://10.172.0.99:9283,http://10.172.0.61:9283` |
| `ceph.capacity.dashboard.username` | `cloudstack-ro` (dashboard role `read-only`) |
| `ceph.capacity.dashboard.password` | Secure (encrypted in the DB). Set it with a POST `updateConfiguration`: the request log blanks `value` when `name` contains `password`/`secret`. |
| `ceph.capacity.dashboard.tls.name` | `ceph.austincloud.com.au`: the name on the mgr certificate when the URLs use IPs. TLS is verified against the JDK CA bundle; it is never disabled. |
| `ceph.capacity.collector.interval` (global) | `300`; restart to apply |
| `storage.dashboard.excluded.pools` (global) | `ext-qnap-nfs` |

Only the active mgr answers (a standby dashboard returns 503, a standby Prometheus module 200 with an empty body), so
list every mgr; the client tries them in order. A failed read keeps the previous snapshot and reports the error and
the snapshot's time.
