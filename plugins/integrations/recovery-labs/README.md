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

**Halo** (`HaloGatewayImpl` is the only class that touches HaloPSA; both HaloPSA beans are `@Autowired(required=false)`, so the module runs without HaloPSA and then says "HaloPSA is not installed"):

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
