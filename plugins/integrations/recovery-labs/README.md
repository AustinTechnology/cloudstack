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
