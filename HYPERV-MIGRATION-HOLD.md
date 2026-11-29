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

# Hyper-V → Proxmox migration: per-VM hold and in-place rehome (Java interface for the plugin)

Lane: core (`hvmig/hold`). Consumer: the migration plugin (`hvmig/ui`, `plugins/integrations/hyperv-migration`).
Development/lab only. Nothing here is deployed.

## What the core provides

| Piece | Where | Purpose |
|---|---|---|
| `com.cloud.vm.MigrationHoldService` | `engine/api` | durable, server-owned per-VM exclusion; HA flag handling |
| `com.cloud.vm.ExternalInstanceRehomeService` | `engine/api` | move an existing managed External VM Hyper-V → Proxmox in one transaction |
| `com.cloud.vm.MigrationHoldOwnerCmd` | `engine/api` | marker for the plugin's own API commands (exempt from the API gate) |
| `ExternalMigrationHoldService` (bean `ExternalMigrationHoldService`, module `core`) | plugin `hypervisor-external` | implementation of the hold; table `external_vm_migration_holds` |
| `ExternalInstanceRehome` (bean `ExternalInstanceRehome`, module `external-compute`) | plugin `hypervisor-external` | implementation of the rehome |

Obtaining the beans: `@Inject MigrationHoldService` works from any module. `@Inject ExternalInstanceRehomeService` needs a module whose
`module.properties` has `parent=external-compute` (the bean lives in that context, next to the adoption verifier it uses).
The plugin's mutating flow must fail closed (refuse to cut over) if either bean is absent.

## Schema

`migration-hold-schema.sql` (resource of the External plugin) is applied by `ExternalMigrationHoldService.start()` and is idempotent
(`CREATE TABLE IF NOT EXISTS`):

* `external_vm_migration_holds(vm_id PK, vm_uuid, job_uuid UNIQUE, original_ha, phase, binding_json, rehome_json, created_at, updated_at)`
* `external_migration_source_guards(provider_cluster, provider_vmid PK, job_uuid, created_at)`

A hold has **no lease and no expiry**. Nothing in the server releases it: not a lost reply, a crash, a restart, an archived job or a timeout.

## Lifecycle of a managed VM (already in CloudStack)

```
preflight ─ acquire (repeat until phase=held) ─ [engine: cutover, boot, finalize standalone disks] ─ rehome ─ releaseAfterRehome
                                  └──────────────── on rollback: [engine: target stopped, source verified] ─ releaseAfterRollback
```

1. `List<String> ExternalInstanceRehomeService.preflight(RehomeRequest)` — before cutover. Empty list = supported. `targetVmid` may be 0 and
   `VolumeMove.providerDisk` null. Do not cut over while it returns blockers (VM snapshots, volume snapshots, ISO, backup offering,
   explicit-dedication group, volume not on External storage, no/!conflicting storage tier, no eligible target storage or disk offering,
   busy/missing adoption claim, target host not native-adoption enabled, target in the same provider cluster, ...).
2. `Hold MigrationHoldService.acquire(vmId, vmUuid, jobUuid)` — idempotent for the same VM id, VM UUID and job.
   First call, in one transaction: locks the VM row, records the **original** `ha_enabled`, inserts the hold (phase `draining`), sets `ha_enabled=0`, reads it back.
   Every call then tries to drain: no active API async job on the VM or its volumes, no VM work job, no orchestration step (`op_it_work`),
   no HA work item, no adoption operation lease, no running External disk change/refresh. When none is left the phase becomes `held`.
   **The engine must not be told to cut over until `Hold.isHeld()`** (call `acquire` again, with a pause, while the phase is `draining`).
   A retry after a lost reply returns the existing hold and never re-reads HA (so it never records the disabled value as "original").
   Another job on a held VM, a UUID mismatch, a non-External VM: `CloudRuntimeException`, nothing written.
3. Engine cutover / boot / finalize. CloudStack writers are refused for the duration (list below).
4. Success: `RehomeResult rehome(RehomeRequest)` then `releaseAfterRehome(vmId, vmUuid, jobUuid)`.
5. Rollback (before finalize, or after verifying the engine restored the source): `releaseAfterRollback(vmId, vmUuid, jobUuid, targetStopped, sourceStateVerified)`.

### Release rules (server-enforced)

* `releaseAfterRehome` requires phase `rehomed`, i.e. `rehome` has committed. Otherwise refused.
* `releaseAfterRollback` requires both attestations `true`, refuses once the VM was rehomed, and compares the VM record
  (host, last host, pod, state and the provider identity details `proxmox_vmid`/`proxmox_cluster`/`adopt_*` with their `External:`/`external.` aliases)
  with the binding captured at acquire. A moved record is refused: roll back means the record is untouched.
* Both name the exact VM id, VM UUID and job UUID (binary compare). Both run one transaction whose last statements are
  **compare-and-set restore of the original HA flag** (`UPDATE ... SET ha_enabled=<original> WHERE ha_enabled=0`) and deleting the hold.
  If HA was changed while held the release is refused and the hold stays. Originally false stays false.
* Nothing else releases a hold. There is no admin API to lift it; recovery is by running the above.

### `rehome` contract

`RehomeRequest(vmId, vmUuid, jobUuid, targetHostId, targetVmid, disksFinalizedStandalone, List<VolumeMove>)`;
`VolumeMove(volumeUuid, providerDisk, targetDiskOfferingId|null)`.

Preconditions refused with `InvalidParameterValueException` (nothing written): `disksFinalizedStandalone` false; hold not this job's or still `draining`;
VM identity/type/state; `volumes` is not exactly the VM's live volumes; any `preflight` blocker; target VM power differs from the CloudStack VM;
target NIC MACs differ from the VM's NICs; a disk size differs from its volume; target VMID already owned or guarded.

One transaction, in this order, then commit:
1. lock the hold (`held`, binding unchanged) and the VM row;
2. tombstone the old adoption claim (`managed` and idle → `released`, VM reference cleared; its row and generation stay);
3. reserve the new claim for `(target cluster, node, VMID)` with the manifest built from the provider snapshot;
4. swap provider identity details (old `proxmox_*`/`adopt_*` removed, new `External:`-prefixed set written);
5. set host/last host/pod/power host to the target host (host stays null for a stopped VM);
6. repoint each volume: pool, path (`storage:volume` as the provider reports it), disk offering, slot — via the existing `moved()` accounting;
7. bind and activate the new claim with the adoption verifier (record vs. a fresh provider read: identity, owner, placement, power, CPU/memory, NICs by MAC/VLAN/bridge);
8. readback of details, volumes and VM placement;
9. phase `rehomed` + audit JSON of the old identity (`rehome_json`) — the last write.

Anything thrown before the commit rolls the whole transaction back; the hold stays `held` and the call may be repeated. After a commit, a repeated call
with the same request returns `alreadyRehomed=true` (a different target is refused).
Preserved: VM UUID, instance name, owner/domain, service offering, template, NIC rows (ids, MACs, IPs), volume rows (ids, UUIDs), usage/resource counts
(counts are adjusted only where the disk offering changes).

### Storage tiers

A disk keeps its tier: exactly one of `Standard SSD`, `Premium HDD`, `Standard HDD`, taken from **tags** through the catalog
`external.migration.storage.tier.catalog` (global setting, JSON `{"<raw tag>":"Standard SSD", ...}`). Never names or substrings. Source offering tier and source pool tier
must agree; target pool tier and the chosen target disk offering tier must equal it. No catalog tag, or tags of two tiers → refused. Several eligible offerings on the
target pool → the caller must pass `targetDiskOfferingId` (offerings must be active, tier-equal, tagged within the pool's tags, usable by the owner, size-compatible).
Pool must be Up, reachable from the target cluster and have capacity (when it reports any).

## Unmanaged source VM (not in CloudStack)

* Plan time: `guardUnmanagedSource(jobUuid, providerCluster, providerVmid)` — refuses if a CloudStack instance/claim already owns that provider identity;
  otherwise records a guard that makes native adoption (`NativeInstanceAdoption.requireUnmapped`) refuse that identity. Idempotent per job. Guard both the source identity
  and the target VMID the migration will create.
* After finalize: `releaseSourceGuard(jobUuid, cluster, vmid)` for the target VMID, then the existing `adoptExternalInstance` (`dryrun=true` first) on the target host with the plan's
  owner/offering/networks. If someone adopted in the gap, the adoption fails closed.

## Write paths that honour the hold

All consult the database through `MigrationHoldService.isHeld` (primary-key lookup, External VMs only). A store failure refuses the write; it is never read as "not held".

| Path | Where | Behaviour while held |
|---|---|---|
| All VM/volume/NIC/snapshot/backup/destroy/update API commands (async and sync) | `ApiDispatcher` → `MigrationHoldApiGate`, at submit **and** when a queued/replayed job runs; VM found from the command's typed entity parameters (VM, volume, snapshot, VM snapshot, NIC) | `InvalidParameterValueException`. `list*/get*/query*/find*` are not blocked. Commands implementing `MigrationHoldOwnerCmd` are exempt. |
| VM work jobs queued before the hold / replayed | `VmWorkJobDispatcher.runJob` | job fails, handler not run |
| VM state transitions | `VirtualMachineManagerImpl.stateTransitTo` (both) | refused |
| Synchronous VM updates/NIC removal | `UserVmManagerImpl` | refused |
| HA (restart, stop, migrate, destroy scheduling; queued HA work) | `HighAvailabilityManagerImpl` | not scheduled; queued items are set `Done` (not kept for after the hold) |
| Power-state sync (reports and "missing") | `VirtualMachinePowerStateSyncImpl`, `handlePower{On,Off}Report...` | no power state written, no missing verdict, no reaction |
| External refresh (API, periodic worker) | `ExternalVmRefreshManager`, `ExternalRefreshWorker` | refused / skipped |
| Disk add/grow/move/offering change, ISO, snapshots, volume sync | `ExternalInstanceLock.hold` | refused before and after taking the lock |
| Extension provider writes: start, stop, reboot, expunge, plug/unplug NIC, attach/detach ISO, VM snapshots, custom actions other than `status statuses getipaddress health hoststats vmstats liststorage getconfig console` | `ExternalPathPayloadProvisioner` | typed failure answer, nothing sent |
| Native adoption of a guarded provider identity | `NativeInstanceAdoption.requireUnmapped` | refused |

## Explicit limits

* **HA flag = the CloudStack record** (`vm_instance.ha_enabled`). The hold and the rehome do not call the provider `setha` action. Provider-side HA of the target (Proxmox ha-manager) and the Hyper-V cluster role fencing are the engine's job; restoring `ha_enabled=true` on the record does not by itself configure Proxmox HA.
* The caller's attestations (`disksFinalizedStandalone`, `targetStopped`, `sourceStateVerified`) are trusted as facts about the outside world; the server verifies only what is in CloudStack and, at rehome, the provider read through the adoption verifier.
* Provider-side custom actions with no VM context (`RunCustomActionCommand` without a VM) cannot be attributed to a VM and are not gated; API-level gating covers the user/admin entry points.
* Backup schedules and snapshot schedulers that act without an API command are covered only through the paths above (External disk lock, provider gate); a backup provider that writes outside CloudStack is not.
* The rehome's single-transaction atomicity relies on the CloudStack `Transaction`; it is unit-tested by call order and failure injection, not against a real CloudStack database. The hold SQL is tested on MariaDB.
* The rehome keeps the VM's template and service offering and refuses a CPU/memory difference (no resize).
* Hyper-V provider identity details other than `proxmox_vmid`/`proxmox_cluster`/`adopt_*` (and their aliases) are left untouched.
* A drain observes the sources listed under `acquire`; a writer that starts between the drain check and its next call is still refused by the gates above (the hold already exists), but one already past a gate is not interrupted.
