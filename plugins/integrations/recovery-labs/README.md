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
