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
