# Recovery Labs plugin (`plugins/integrations/recovery-labs`)

Native fork plugin for the top-level **Recovery Labs** menu: SureBackup-style verification of customers' Veeam backups. A run restores each VM of a
verification job into an isolated lab, proves it healthy (boot, heartbeat, network and application checks, console screenshot, a file read from
inside the restored VM), keeps the evidence and reports it. Phase 2 (one-click failover) reuses the same machinery.
Design: `Docs/RecoveryLabs/DESIGN.md` rev 2 (rev 1 approved by Damian on 2 Dec 2026, phase 1a first); decisions D1-D7 in `Docs/RecoveryLabs/PLAN.md`.

## Layout

```
recovery-labs/
  pom.xml
  src/main/resources/META-INF/cloudstack/recovery-labs/{module.properties, spring-recovery-labs-core-context.xml, spring-recovery-labs-<lane>-context.xml (lanes)}
  src/main/resources/org/apache/cloudstack/recoverylabs/schema/{10-core,20-restore,30-sandbox,40-evidence,50-schedule,60-report,70-billing,80-failover}.sql
  src/main/java/org/apache/cloudstack/recoverylabs/
    core/      manager, store (RlStore + JdbcRlStore), SchemaInstaller, ConfigKeys, access rules, History, alert type 125, JobSpecs, RlServices
    core/api/  the 22 core commands and their responses
    core/vbr/  VbrRestClient and VspcClient, lifted from plugins/backup/veeam (that module is not edited)
    core/pve/  PveRest, the shared Proxmox API client
    engine/    RunEngine (admission + the step machine), RunEngineManager (threads, RunControl), OrphanService (sweeper), rules (Status, Result, Admission, Retention)
    spi/       the interfaces lanes implement or call, and their value types
  tools/       sql_audit.py + db_check.sh: the MariaDB smoke and EXPLAIN audit
ui/src/config/section/recoverylabs.js     the menu, owned by core; lanes never edit it
ui/src/views/recoverylabs/<Name>.vue      a lane's page or tab, found by file name
```

## Core section

Design: DESIGN 2, 3.1, 3.3, 3.4, 3.6, 4, 5.3, 9, 12.2. As built: DESIGN section 14.

**What core gives a lane**

| Need | Use |
|---|---|
| Restore a VM (restore lane) | implement `spi.RestoreDriver`, declare it as a bean in `spring-recovery-labs-restore-context.xml`; core picks the first driver whose `supports(source, target, platform)` is true |
| Targets (restore lane) | implement `spi.TargetCatalog` over `rl_target` (find, list, real capacity) |
| Lab VLANs, verifier, checks (sandbox lane) | implement `spi.LabNetwork` and `spi.Verifier` |
| Screenshot, file proof, evidence storage (evidence lane) | implement `spi.EvidenceCollector` and `spi.EvidenceStore` |
| Leftover cleanup | every lane that creates something outside the database registers a `spi.ResourceReaper` for its kinds, and may register an `spi.OrphanScanner` |
| Write-ahead log | `spi.ResourceLog`: `intend` then the vendor call then `created`, and `deleted` only after the delete is read back |
| Start a run (scheduler lane) | inject `spi.RunControl` (`enqueue`, `hasActiveRun`, `recordSkipped`) |
| Run finished (reports, billing lanes) | implement `spi.RunListener` |
| History, alerts | `spi.HistoryService.record(...)`, `spi.RlAlerts` (type 125, a fault alerts on its first appearance, unchanged state never alerts) |
| Proxmox REST (restore, sandbox, evidence) | `core.pve.PveRest` (API-token auth, form writes, `data` envelope); one client, not three. Target settings travel in `TargetRef.config` under the keys of `spi.TargetConfig` |
| Role rules | `core.RlAccess.requireRead / requireRun`, `mayRead(domainId)` |
| Retention | `engine.RetentionPolicy.expiry(...)`: a report never pins a passed run's artefacts |
| Schema | replace your numbered file under `schema/`; plain `CREATE TABLE IF NOT EXISTS`, no foreign keys into another lane's tables; `SchemaInstaller.addColumnIfMissing` for later columns |
| Config keys | core registers `recoverylabs.mode`, `.enabled`, `.customer.run.enabled`, `.max.concurrent.runs`, `.run.max.minutes`, `.vm.boot.timeout.minutes`, `.admission.ram.factor`, `.failover.reserve`, `.sweeper.*`, `.vspc.*`, `.vbr.validate.ssl`; a lane registers its own |

Core ships stand-ins for every interface (`RlServices`), so it builds and runs alone: a lane that is not installed fails with `NotInstalledException`,
and a queued run whose lab has no target waits as **Input Required**.

A new API command must contain `RecoveryLab` (`tools/apidoc/gen_toc.py` maps that to the category `Recovery Labs`; the check comes first, because
`sendRecoveryLabReportToHalo` also contains `Halo`). Secret parameters are named `password`, `secretkey`, `accesskey`, `privatekey` or a name
containing `secret` so ApiServlet masks them; JSON parameters need an explicit `length`; a response never uses the keys `jobid` or `jobstatus`
(the job object is `verificationjob...`). `CoreWiringTest` scans for all of this.

Run `tools/db_check.sh` after changing any SQL.

Lanes append their own section below.

## Restore section

Design: DESIGN 3.2 and 5. As built: DESIGN section 15. The restore lane owns `restore/**`, `schema/20-restore.sql`, `spring-recovery-labs-restore-context.xml`,
`ui/src/views/recoverylabs/Targets.vue` (and `targets.js`) and `tools/sql_audit_restore.py` + `tools/db_check_restore.sh`.

**Commands (23-28, all admin only)**

| Command | What it does |
|---|---|
| `listRecoveryLabTargets` | The places labs run, with the cluster's friendly name, the driver a restore would use and the stored readiness. `targetid` is the numeric id that `createRecoveryLab` takes |
| `addRecoveryLabTarget`, `updateRecoveryLabTarget` | `tokensecret` (the Proxmox lab token secret) is encrypted, write-only and never returned; leaving it out of an update keeps the stored one |
| `addRecoveryLabTarget`, `updateRecoveryLabTarget` | `workerid` is the worker's id as `listRecoveryLabWorkers` returns it (UUID); blank clears it, and then the only Ready worker is used. The internal numeric id is refused |
| `deleteRecoveryLabTarget` | Refused while a lab uses the target; clears the stored secret |
| `testRecoveryLabTarget` | Read-only checks (below); stores `Ready` or `Not ready` and one `OK:` / `WARN:` / `FAIL:` line per check in `readinessdetail` |
| `listRecoveryLabRestorePoints` | The restore points of one backup object (`listRecoveryLabBackupObjects` is core's), newest first, with their age |

**Drivers** (`restore/`, all declared in the restore context; the engine takes the first whose `supports()` is true, so they are `Ordered`)

| Key | Class | Selected when |
|---|---|---|
| `lab-clone` | `LabClone` | `recoverylabs.restore.labclone.enabled` is true (default false). Test only: clones a template VM instead of restoring, for the L1 acceptance on the nested lab Proxmox. The job VM's backup object reference is the template VMID. While on it shadows the real drivers |
| `pve-ir` | `ProxmoxInstantRecovery` | `recoverylabs.restore.driver` is `pve-ir` (default): a `vbr` source, a Proxmox backup, a Proxmox target |
| `pve-newvm` | `ProxmoxRestoreNewVm` | `recoverylabs.restore.driver` is `pve-newvm`: the fallback, a full restore to the target's restore storage |
| `kvm-publish`, `kvm-ovirt` | `KvmPublishCopy`, `KvmViaControlService` | never (phase 1c): `supports()` is false and every other method refuses |

`pve-ir` sends the plug-in's `instantRecovery` with `restoreToOriginal=false`, `forceDeleteExistingVm=false`, a `targetVmId` from the target's VMID range,
`targetVmName=rl-<run>-<vm>`, `powerOnVmAfterRestore=false`, `disconnectNetworksAfterRestore=true`, the disks on `staging_storage` and the adapters mapped to the
lab bridge. When the VM appears it puts the pool and tag on it, sets `onboot=0` and disconnects any NIC Veeam left connected. Teardown stops the session and
deletes whatever Veeam left; there is no migrate call in `VeeamApi`, so it cannot migrate. The plug-in's state and message go into the handle, `LabVmRef.attrs`
and History. A `cc_recovery` source (phase 1b) is resolved and rescanned by `CcRecovery` only while `recoverylabs.restore.ccrecovery.enabled` is true (default false).

**Config keys** (all `Advanced`, registered by `RestoreManagerImpl`): `recoverylabs.restore.driver` (`pve-ir`), `recoverylabs.restore.labclone.enabled` (`false`),
`recoverylabs.restore.ccrecovery.enabled` (`false`), `recoverylabs.restore.timeout.minutes` (`30`: how long a session may take to publish or finish).

**What the target test checks** (`TargetTester`): the API and token; the token's privileges on `/pool/<pool>` (`VM.Allocate`, `VM.Config.Disk|CPU|Memory|Network|Options`,
`VM.PowerMgmt`, `VM.Console`, `VM.Audit`, `VM.GuestAgent.Audit|FileRead|Unrestricted`, `Pool.Allocate`) and `Datastore.AllocateSpace|Audit` on the lab storages, and that
it holds nothing but audit privileges at `/`; that the pool, the VMID range and the tag hold no VM that is not a lab VM; staging and restore storage (free space, staging
is a file storage, a Ceph restore storage needs the per-node keyring symlink, which the API cannot show, so it is a warning); the `rl-verifier` template; a VLAN-aware
bridge on every online node; that each VBR source's Veeam plug-in lists the cluster's nodes; and (Q10) whether a Proxmox or Veeam backup job's scope can include the lab pool.

**ext_ref formats** (what a `rl_resource` row of this lane holds; `ExtRef`): `pve:<targetId>:<vmid>` (`pve_vm`); `ir:<sourceId>:<labVmName>` then `irs:<sourceId>:<sessionId>`
(`veeam_ir_session`: the first is written before the call, when the session id is not known, and closed when the second exists); `rs:` then `rss:` the same for
`veeam_restore_session`; `pub:<sourceId>:<mountId>` (`veeam_publish`, 1c); `rbd:<targetId>:<node>:<storage>:<volume>` (`rbd_image`).

**Safety rules the code enforces** (`PveOps.destroyLabVm`, `RestoreCleanup`): a VM is deleted only inside the target's VMID range **and** only when its name starts with `rl-`;
a disk image only when it is named `rl-` or belongs to a lab VMID; a VMID is never reused while this server still holds it; `forceDeleteExistingVm` is always false. The orphan
scanner reports `allMarkers` true only for a VM that has the pool, the range, the tag and the name; sessions and images are alert-only for the sweeper.

**Using it**: add the target (`addRecoveryLabTarget`, or Recovery Labs, Targets in the UI), press Test, fix every `FAIL`, then create the lab with `targetid` set to the target's
numeric id. SQL for this lane is audited with `tools/db_check_restore.sh` (schema applied twice, every statement of `JdbcTargetStore` EXPLAINed on MariaDB 10.11).

## Sandbox lane

Design: DESIGN 6. As built: DESIGN section 16. Package `sandbox/`, schema `30-sandbox.sql` (`rl_vlan`, `rl_script`), context `spring-recovery-labs-sandbox-context.xml`, UI `ui/src/views/recoverylabs/Sandbox.vue` (VLANs tab with free, leased and quarantined states; Scripts tab).

**What it implements for core**

| Interface | Class | Notes |
|---|---|---|
| `LabNetwork` | `LabNetworkImpl` | `lease` takes the lowest free pool VLAN for the run (one `UPDATE ... WHERE state='free' ORDER BY vlan LIMIT 1`, so two management servers cannot take the same one; a second call for the same run returns the same VLAN). `attach` rewrites **every** `netN` of the powered-off VM to the lab bridge and tag (model and MAC kept, `trunks` dropped, link connected) in one config write. `verifyIsolated` re-reads `config?current=1` and throws unless every NIC has the lab bridge, the lab tag and no trunk, and the run still holds the lease. `release` frees by run (core may pass VLAN 0). `quarantine` keeps the VLAN out of the pool until `release` (the Orphans page, `purgeRecoveryLabOrphan`). |
| `Verifier` | `VerifierImpl` | A full clone of `rl-verifier` per run with exactly one NIC on the lab VLAN, started, driven only through QGA. `run` never throws: a failed or unrunnable check is a `CheckResult` with `passed=false`. |
| `ResourceReaper` | `VerifierReaper` | `verifier_vm` only. Core releases the `vlan_lease` row through `LabNetwork`. |

Safety rules the code enforces, each with a test: the lane never edits or deletes a VM outside the target's lab VMID range, never changes the NICs of a VM that is not stopped, deletes only a VM named exactly `rl-<run>-verifier`, and refuses a verifier whose guest sees more than one network interface or a default route.

**Pool rules** (`addRecoveryLabVlans`, all or nothing): 2 to 4094; refused when inside any physical network's guest range (`physical_network.vnet`), used by a CloudStack network (`networks.broadcast_uri`), a CloudStack public or direct range (`vlan.vlan_id`), a traffic-type VLAN, VLAN 300, or listed in `recoverylabs.sandbox.reserved.vlans` (default `120,200`: the management and Ceph cluster VLANs from the fleet design, to be confirmed against the switches, Q6). `removeRecoveryLabVlans` refuses a VLAN that is leased or quarantined.

**Config keys** (registered by this lane): `recoverylabs.sandbox.reserved.vlans`, `recoverylabs.sandbox.verifier.boot.seconds` (180).

**Target settings it reads** (`TargetRef.config`, keys of `spi.TargetConfig`, set by the restore lane's target): `pve.api`, `pve.tokenid`, `pve.tokensecret` (in memory only), `pve.validatessl`, `bridge` (required: the node bridge that carries the lab VLANs), `pool`, `tag`, `vmid.min`, `vmid.max`, `verifier.template`. The lab's `verifier` JSON may override `{"cpu":1,"ram":1024,"template":<vmid>,"storage":"<name>"}`. Verifier VMIDs are taken from the **top** of the range downwards; the restore lane counts up.

**Proxmox privileges the lab token needs for this lane** (from DESIGN 3.2; unproven until the lab, see below): on `/pool/recoverylabs` `VM.Allocate`, `VM.Config.*`, `VM.PowerMgmt`, `VM.Audit`, `VM.GuestAgent.Audit`, `VM.GuestAgent.Unrestricted` (`agent/exec`), `Pool.Allocate` (the clone is created into the pool); on the template `VM.Clone` and `VM.Audit`; `Datastore.AllocateSpace` on the clone's storage; `SDN.Use` on the lab bridge. Not needed and not used: `skiplock`, `purge`, `Sys.*`.

**Checks** (DESIGN 6.3). Every check is one `agent/exec` of `/bin/sh` with the generated script on stdin, because the shared client sends one `command` element. Every value that came from a job is single-quoted; host names and URLs are validated first. Output is capped at 64 KiB.

| Type | Params (all strings) | Passes when |
|---|---|---|
| `ping` | `host` (default the VM's test IP), `count` (5) | at least one reply |
| `tcp` | `port` (required), `host` | `nc -z` connects |
| `http` | `url`, or `scheme`, `host`, `port`, `path`; `status` (`200`, lists and ranges), `regex`, `method` GET or HEAD, `verify_tls` (false) | status accepted and body matches |
| `dns` | `name` (required), `server` (the test IP), `type` (A), `port`, `answer` (`false` to accept NOERROR with no records) | `dig` answers NOERROR with at least one record |
| `ldap` | `host`, `scheme`, `port`, `base` | `ldapsearch -x -s base` of the rootDSE exits 0 |
| `script` | `script` (name), `version` (default latest), `args` with `{{ip}}` and `{{vm}}`, `timeout`; `where=guest` runs it in the restored VM through its own agent | exit 0 |

`heartbeat` is answered by the restore driver; the verifier returns *skipped* for it. A VM's `test_ip` may carry a prefix (`10.1.2.15/24`); without one the subnet is /24. Before the first check against a subnet the verifier takes one address on it (the last usable host, or the one before when that is the VM): this replaces the design's per-job `verifier_ips`, which core's job model does not carry. A check can pin it with `params.source` (`10.1.2.200/24`).

**Scripts**: versioned, one row per version (`rl_script`), at most 64 KiB (the text and its arguments together must fit the 64 KiB that Proxmox accepts for `input-data`), 1 to 300 s, interpreter `sh` (verifier or Linux guest) or `powershell` (Windows guest, `where=guest`). An edit writes the next version; a deleted name is never reused for an old version number. The verifier result says which version ran (`script smb-check v3 exited 0`). Only a Root Admin sees a body; a customer of an enabled domain sees names and descriptions. Do not put passwords in a script.

**`rl-verifier` template build notes** (one template per lab target, on storage every lab node can read, because the verifier is a full clone and may be created on another node):

1. Debian 12 or newer, minimal, 1 vCPU, 1 GiB RAM, 4 GiB disk (virtio-scsi or virtio-blk), SeaBIOS, **one** virtio NIC on any bridge (the clone is re-tagged), VM option `agent: 1`. No cloud-init drive.
2. Packages: `qemu-guest-agent iputils-ping curl netcat-openbsd python3 ldap-utils smbclient dnsutils iproute2 coreutils` (`timeout`, `ip`, `ls`, `mktemp`, `head` are used by the generated scripts). `systemctl enable qemu-guest-agent`.
3. **No networking of its own**: remove every DHCP client and network configuration (`/etc/network/interfaces` keeps only `lo`; disable `systemd-networkd` and `NetworkManager`, remove `dhclient`/`dhcpcd`), disable IPv6 (`net.ipv6.conf.all.disable_ipv6=1`, `net.ipv4.ip_forward=0`). The verifier must not ask a DHCP server in the lab VLAN for an address, learn a default route, or answer router advertisements. The lane brings the interface up and assigns the address through QGA and refuses a verifier that shows a default route or more than one interface.
4. No SSH server, no password for any account, no console login: QGA is the only control path. Clear `/etc/machine-id` and the SSH host keys so clones differ. Time zone UTC.
5. `qm template <vmid>`. Put the VMID in the target's `verifier.template`. Smoke test before the first run: clone it by hand onto a spare test VLAN with one NIC tagged, start it, `qm guest exec <id> -- /bin/sh` must work, `ls /sys/class/net` must show `lo` and one interface, `ip route show default` must print nothing.

**Verification of this lane**: unit tests under `src/test/java/.../sandbox/` run over `FakePve` (a scripted stand-in for the lab Proxmox that records the contract the lane relies on) and an in-memory pool store; `tools/db_check_sandbox.sh` applies every schema file twice on MariaDB 10.11, `EXPLAIN`s every statement of `JdbcSandboxStore` and `JdbcNetworkFacts` and runs the lease, release, quarantine and script statements as a scenario. `tools/sql_audit.py` and `tools/db_check.sh` are core's and only read `JdbcRlStore`.

## Evidence lane

Design: DESIGN 7 (and 2.2, 2.3, 4.6, 12.1 commands 36-44). As built: DESIGN section 17. Package `evidence/`, worker `tools/recovery-labs-worker/`, schema `40-evidence.sql`, UI `Workers.vue` and `EvidenceTab.vue`.

**What it gives core.** `EvidenceCollectorImpl` (`screenshot`, `extract`), `EvidenceStoreImpl` (`put`, `putReport`, `downloadUrl`, `purge`, plus `readVerified`) and `EvidenceReaper` (kinds `rbd_clone` and `worker_mount`), all found by `RlServices` through their interfaces. The run manifest is core's `put(run, null, manifest.json)`; nothing here builds it.

**Commands (9).** `listRecoveryLabWorkers`, `addRecoveryLabWorker`, `updateRecoveryLabWorker`, `deleteRecoveryLabWorker`, `testRecoveryLabWorker`, `listRecoveryLabEvidence`, `downloadRecoveryLabEvidence`, `updateRecoveryLabEvidenceStore`, `testRecoveryLabEvidenceStore`. The evidence list and download are scoped like core's reads (the run's domain must be visible and `recoverylabs.enabled`); the rest are root-admin only. RGW keys are `accesskey` and `secretkey`: encrypted with `DBEncryptionUtil`, write-only, never returned, never logged. `testRecoveryLabEvidenceStore settingsonly=true` returns the saved settings without connecting (there is no `get` command; the Workers page uses it on load).

**Config keys.** `recoverylabs.retention.run.days` (90) and `recoverylabs.retention.failed.days` (400), Global with a Domain override, and `recoverylabs.evidence.bucket` (`recoverylabs-evidence`). The endpoint, region and keys live in `rl_evidence_store` (one row) and are set with `updateRecoveryLabEvidenceStore`.

**Contract with the restore lane (`LabVmRef`).** `vm(handle)` must give `node`, `vmid`, `name`, `disks` and `attrs`. `disks` entries are `rbd:<pool>/<image>`, `file:<path>` or a Proxmox volume id `<storage>:<volume>` (what `PveOps.diskVolumes` returns; the collector resolves it with `GET /nodes/{n}/storage/{s}/content/{volid}`). The collector finds the target by `attrs["target.id"]`, else by `attrs["target"]` (the target's name, which the restore lane sets), else it is the only target. `attrs["run.id"]` or `attrs["run.uuid"]` lets it write `rbd_clone` and `worker_mount` intent rows to the write-ahead log; without them the worker's own journal is the only record. The target's `worker.id` setting (`TargetConfig.WORKER_ID`, a worker id or uuid) names its worker; with exactly one usable worker it is inferred.

**Worker access (the hvmig pattern).**
1. `addRecoveryLabWorker` generates an ECDSA P-256 key. Only the public key and the `authorized_keys` line come back: `command="/usr/local/sbin/rl-worker-wrapper",restrict ecdsa-sha2-nistp256 AAAA... rl-worker-<name>`. Add `from="<management server addresses>"` by hand if you want it.
2. The host key is pinned: given at add time, or pinned by the admin action `testRecoveryLabWorker pin=true` (which also adopts the `rl-worker.pyz` hash the worker reports). A key that does not match is refused before anything is sent.
3. The wrapper starts `rl-worker.pyz` only when its SHA-256 is in `/etc/rl-worker/allowed.sha256`; every reply carries `pyz_sha256` and the plugin refuses a reply from any pyz other than the hash it holds.
4. JSON request on stdin, JSON reply on stdout, one operation per call (`capabilities`, `screenshot`, `extract`, `cleanup`). The VNC ticket and the Proxmox authorization header travel only in that request.
Worker states: Pending (just added or changed), Ready, Limited (reachable, no offline extraction: missing `qemu-nbd`, `rbd`, `mount`, `blkid` or root), Untrusted (pyz not allowed), Failed. Install and sudoers lines are in `tools/recovery-labs-worker/README.md`.

**Screenshot.** `POST /nodes/{n}/qemu/{id}/vncproxy` with the lab token (`websocket=1`, `generate-password=1`, retried without the latter on an older Proxmox), then the worker opens `.../vncwebsocket?port=&vncticket=` with the same token and runs one RFB grab (VNC auth with the ticket, Raw encoding, PNG out). It records `blank` when the screen is one colour. The design's direct TCP variant exists as `transport=tcp` in the worker and is not used by default.

**File proof order.** Offline from the restored disk first (RBD: snapshot, clone `rl-<run>-<vm>-ev`, `qemu-nbd --read-only`, `mount -o ro,nodev,nosuid,noexec` with `ntfs3` then `ntfs-3g`, `noload` for ext4, `norecovery,nouuid` for xfs; an Instant Recovery qcow2: `qemu-nbd --read-only --force-share`), then QGA `file-read` through the plugin's own Proxmox call, then a `FlrReader` bean when one is registered (none is shipped), labelled "from restore point, not from restored VM". Every artefact says which path produced it in `meta["method"]` and `meta["source"]`, and what failed on the way in `meta["fallback_from"]`. A file nothing could read has `meta["unavailable"]` and is never stored or counted as a pass. By default only the size, the whole-file SHA-256 (`meta["sha256"]`) and the first 4 KiB are kept; the full content (up to 16 MiB) only when the job asks (`keep_content`).

**Storage.** `runs/<domain uuid>/<run uuid>/<vm>/<artefact>` and `reports/<domain uuid>/<name>` in the private bucket, path-style S3 with Signature V4 over the module's own HTTP client (no AWS SDK dependency). The hash is checked before the upload and against the store's ETag after it, and re-checked on every read; a mismatch is an integrity error. Delete removes every version (the bucket has versioning on). Downloads are a 10 minute presigned URL when a public endpoint is configured, otherwise the verified bytes in the API response (up to 16 MiB).

**Retention.** A daily purge (`RetentionPurger`, a `ManagedContextRunnable` on a single thread, first run 15 minutes after start) applies `engine.RetentionPolicy.expiry` to each ended run and removes its objects; the rows and their hashes stay. A report never pins artefacts.

**Proxmox token privileges used (none proven on a real Proxmox yet).** `VM.Console` (vncproxy and vncwebsocket), `VM.GuestAgent.FileRead` (QGA fallback), `Datastore.Audit` on the storages that hold the restored disks (volume id to path). Offline extraction needs no Proxmox privilege but a Ceph key (`client.recoverylabs`, rbd profile on the lab pools) on the worker.

SQL: `tools/db_check_evidence.sh` (core's `db_check.sh` does not read `JdbcEvidenceRepo`).

## Scheduler + UI lane

Design: DESIGN 3.5 and 12.2 (Overview). As built: DESIGN section 18. Package `schedule/`, schema `50-schedule.sql` (`rl_schedule`), context `spring-recovery-labs-scheduler-context.xml`, UI `Schedules.vue`, `SchedulesTab.vue`, `Overview.vue`.

| Piece | Class | Notes |
|---|---|---|
| Commands (#45-48) | `schedule/api/command/*` | `listRecoveryLabSchedules` (all roles, scoped), `createRecoveryLabSchedule`, `updateRecoveryLabSchedule` (pause and resume are `state`), `deleteRecoveryLabSchedule` (Admin and Domain Admin; a Domain Admin only while `recoverylabs.customer.schedule.enabled` is true for the domain, checked in code after `RlAccess.requireRead`) |
| Manager | `ScheduleManagerImpl` | the four commands, History (`SCHEDULE_CREATED`, `_UPDATED`, `_PAUSED`, `_RESUMED`, `_DELETED` on the job), and the single-thread executor: a 60 s tick in a `ManagedContextRunnable`, first tick 90 s after start |
| Tick | `ScheduleRunner` | pure over `ScheduleStore`, core's `RlStore`, `RunControl`, `RlAlerts` and a clock; the unit tests drive it with core's `Harness` |
| Cron | `CronRules` | five fields (Spring's `CronExpression` wants six, so `0 ` is put in front), read in `recoverylabs.timezone`; refused when any two of the next 200 fires are closer than `recoverylabs.schedule.min.interval.minutes` |
| Store | `JdbcScheduleStore` | every statement is a `Q_` constant, audited by `tools/sql_audit_schedule.py` through `tools/db_check_schedule.sh` |

**Config keys** (registered by this lane): `recoverylabs.customer.schedule.enabled` (Domain, false), `recoverylabs.schedule.min.interval.minutes` (60), `recoverylabs.timezone` (Australia/Perth; DESIGN 2.3 gives it to this lane, and the reports lane should read it, not register it).

**Rules of the tick**

- A fire queues `RunControl.enqueue(job, Trigger.SCHEDULE, null, false, null)`; the schedule then waits (`pending`) for that run to leave the queue.
- A fire while the job has an active run is History `Skipped (previous run still active)`; a disabled job or `recoverylabs.mode=off` is `Skipped (<reason>)`.
- A queued run older than `window_end_minutes` is closed with `RunControl.cancel` and recorded `Skipped (no capacity)`. Three such skips in a row raise alert 125 (and again every third). A run that starts resets the count; a run an admin cancels by hand neither counts nor resets.
- A fire that is more than the window late (the management server was down) is recorded `Skipped (missed: ...)` and not replayed.
- Two management servers: the tick moves `next_fire` with a compare-and-set, so only one fires a schedule; the wait is settled the same way.
- A schedule whose job is gone is dropped by the tick. The job's delete does not know about schedules (that is core's command).

**UI.** The job's Schedules tab and the Schedules page share one table (`schedule/ScheduleTable.vue`): readable cron ("Every day at 02:00") with the raw cron beside it, next and last run in `recoverylabs.timezone` (the server formats them, so a customer in another zone still sees AWST), create/edit/pause/resume/delete when the caller has the create API. The Overview reads `listRecoveryLabRuns` (newest 1000), plus `listRecoveryLabCapacity` and `listAlerts` (type 125) only for a caller who has those APIs, and works out the 7-day counts, the verified percentage per customer (dry runs and Cancelled runs are not counted) and what is running or queued in the browser (`overview/stats.js`). `en.json` keys are inserted after `label.recoverylabs.source.delete`.

Run `tools/db_check_schedule.sh` after changing the SQL (own container name, so it never removes another lane's `rlcheck`).

## Reports lane

Design: DESIGN 3.7 and 8. As built: DESIGN section 19. Package `reports/`, schema `60-report.sql` (`rl_report`), context `spring-recovery-labs-reports-context.xml`, UI `ui/src/views/recoverylabs/Reports.vue` (the Reports page), `ReportTab.vue` (the Report tab of a run) and `reports/` (table, viewer, logic).

**What it implements for core**: one bean, `ReportManagerImpl`, which is the `spi.RunListener` core calls from `REPORTING`, the `ReportService` behind the four commands, and the owner of one single-thread timer (a `ManagedContextRunnable`, every 5 minutes after a 2 minute delay).

| Command | Who | What |
|---|---|---|
| `listRecoveryLabReports` | all roles, scoped to the caller's domain (`recoverylabs.enabled` for a customer) | rows without their bodies; the Halo columns and the bucket key only for a Root Admin |
| `generateRecoveryLabReport` | Root Admin | `runid` writes the run report of a finished, non-dry run; `domainid` (and `period`, default last month in AWST) writes a monthly report. Always a new row. |
| `downloadRecoveryLabReport` | all roles, scoped | the stored page, checked against its SHA-256, with each `rl-evidence:<id>` link replaced by a presigned URL valid for 10 minutes; `url` (the report object itself) for a Root Admin only |
| `sendRecoveryLabReportToHalo` | Root Admin | sends one report again as a private note, whatever the job's `halo_notes` says |

**Run report** (`ReportRenderer.run`, one self-contained HTML page with a print stylesheet): customer (Halo client name, else the domain), job, lab, trigger, start and end in AWST, result; per VM the restore point and its age (RPO), boot time, every check with its timing, the screenshot as a thumbnail linking the full size, each file proof with hash, size and method, and the VM's warnings and error; footer with the run id, the evidence manifest hash (`rl_run.manifest_sha256`), the worker package hash and the generation time. It is written when the run finishes (core calls `finished`), not for a dry run, and goes into the evidence bucket through `EvidenceStore.putReport` (key `reports/<domain uuid>/<name>`). A report names artefacts by key and hash only and never pins one. It also keeps its body in `rl_report.body`: `EvidenceStore` has no read call, and a bucket with no public endpoint gives no presigned URL, so the page must be showable without the bucket. If the evidence lane is missing or the bucket refuses the put, the row says so in `storage` and the report still exists.

**Monthly report** (`ReportRenderer.monthly`): per customer and calendar month in AWST: runs and pass rate (verified plus verified with warnings, over runs that reached a verdict; cancelled runs and dry runs are not counted), the latest verified restore point of each VM (a VM that came up healthy counts even when another VM failed the run, but not in a cancelled run or one that ended in a machinery error), VMs never verified that month with the reason, stale backups (`Failed (stale backup)`), and open failures (a job whose newest counted run failed). It is written on the 1st at 09:00 AWST for last month, for every customer with an enabled job or a run in that month, and a management server that was down at 09:00 still writes it for 3 days. `rl_report.sched_key` (`monthly:<domain id>:<yyyy-mm>`, unique) stops two management servers writing the same month twice; an on-demand report has no key.

**Halo** (`HaloGatewayImpl` is the only class that touches HaloPSA; its HaloPSA beans are `@Autowired(required=false)`, so the module runs without HaloPSA and then says "HaloPSA is not installed". HaloPSA's `TicketLinks` and `FeatureModes` live in the halopsa module context, which this module (a sibling under `api`) cannot see, so they arrive through `HaloSpiExports`, a holder HaloPSA declares in the core context and fills at start; found in L1, where every note said "HaloPSA is not installed"):

| Setting | Value |
|---|---|
| `recoverylabs.halo.mode` | `off`, `dryrun` (default) or `live`. The effective mode is the lower of this and HaloPSA's tickets mode (`FeatureModes.modeFor(TICKETS)`, itself capped by `halopsa.write.mode`). |
| `recoverylabs.retention.report.days` | 400. Removes the report row and its own bucket object, never the evidence it names. Zero turns the purge off. |
| job `halo_notes` `off` | nothing is sent automatically |
| job `halo_notes` `on_failure` | a run that ends Not verified or Error: ticket per job per month plus a private note. A run that passes after such a failure was noted the same month: a note saying it verified again. The ticket is left for the technician. |
| job `halo_notes` `always` | the same as `on_failure`, and the scheduled monthly report is added as a private note to that month's ticket (opened if there is none) |

The ticket is `openOrCorrelate(TicketIntent(dedupe="recoverylabs:<job uuid>:<yyyy-mm>", haloClientId, summary, details, customerVisible=false, originTag="recoverylabs"))` and the text goes in with `addNote(ref, text, publicNote=false)`. In `dryrun` nothing is sent and the report row records `dry run: nothing sent` and the exact text it would have sent; `off` records that nothing was sent; a failed send is recorded as `failed` with the reason and never reaches the run engine. Every text says "Austin Cloud" and names the report by id and SHA-256. A manual `sendRecoveryLabReportToHalo` re-sends one row; for a monthly report it notes every job of the customer that has a Halo client.

**Table**: `rl_report` is never edited after it is written except the `halo_*` columns. `tools/db_check_report.sh` (container `rlcheck-reports`) applies every schema file twice on MariaDB 10.11, `EXPLAIN`s every `Q_*` statement of `JdbcReportStore`, `JdbcEvidenceIndex` and `CloudNames`, and runs the insert, the unique scheduled key, the list filters, the failure lookup, the Halo update, retention and a 1 MiB body as a scenario. `rl_evidence`, `rl_worker` and `halo_client_cache` are read only (stand-ins in the audit, with the columns the lane selects).

**UI**: the Reports page lists run and monthly reports (kind filter), shows them in a sandboxed frame (`sandbox="allow-same-origin"`, no scripts) with Print and Download, and for a Root Admin offers Generate and Send to Halo; the Report tab on a run lists that run's reports and polls every 15 s until the run's report exists. Print is the browser's: the stored page carries its own print stylesheet.

**Verification of this lane**: unit tests under `src/test/java/.../reports/` over scripted fakes (a recording Halo, a recording evidence store, an in-memory report store and core's in-memory run store); `ui/tests/unit/views/RecoveryLabsReports.spec.js`. No real Halo, bucket, VBR or Proxmox was called.

## L1 lab acceptance notes (integration, 2 Dec 2026)

- **Customer menu.** `RecoveryLabsMenuApiChecker` (core context; the module has `parent=api`) leaves every `*RecoveryLab*` command out of `listApis` for a non-admin whose domain has `recoverylabs.enabled=false`, so the menu hides. It never refuses a call. A `listApis` signed with API keys skips the checker (stock key-pair branch); the UI uses a session.
- **Shutdown.** A run thread interrupted by a management stop returns without teardown; `recover()` at the next start tears it down and closes it as Error ("The management server restarted while the run was in progress").
- **Lab clone cancel.** `LabClone.teardown` waits for its clone task first: Proxmox lists a VM being cloned as `VM <id>`, which the delete refuses (no `rl-` name).
- **Orphan scanner.** A VM named by a live run's `verifier_vm` row (`<target>/<node>/<vmid>`) is not an orphan.
- **Log masking.** Fork `StringUtils.cleanString` masks any query or JSON key ending in `secret` (`tokensecret`, `apisecret`), not only `clientsecret`.
- **Worker account.** `rlworker` needs a login shell (`/bin/sh`): sshd runs the forced command through it.
