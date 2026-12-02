# Licensing (SPLA) plugin: core lane

`plugins/integrations/licensing` (artifact `cloud-plugin-integrations-licensing`, Spring module `licensing`, alert type 126 `ALERT.LICENSING`).
Design: `Docs/Licensing/DESIGN.md` rev 3 (approved 2 Dec 2026) in the CloudStack Work project; as-built section 17 there. This README is the short map.

## What core owns

| Package | Content |
|---|---|
| `core` | `LicensingManagerImpl` (PluggableService, 11 commands), `SchemaInstaller`, `LicensingDb` (JDBC over `TransactionLegacy`), `HistoryService` (`spla_history`), `LicensingAlerts` (126, transition-only), `LicensingAlertEvaluator`, `LicensingAccess`, `LicensingConfig` |
| `catalogue` | `Product` (one version of a licence product, counting rules as data), `ProductStore`, `CatalogueManager` (versioning, retire, seed import) |
| `assign` | `Assignment`, `AssignmentManager` (declarations, exemptions, directory overrides, dated), `FrozenGuard` |
| `engine` | `VmSampler` (hourly, hours not ticks), `Evaluation` (the four evaluators, pure), `DayEvaluator` (DB around it, gap fill), `PeriodQuantities` (the only month aggregation), `UsageManager`, `SamplerScheduler`, `VcpuLadder` |
| `spi` | `OsClassProvider`, `HostCoreProvider`, `UserCountProvider`, `FrozenPeriods` and `LicensingProviders`, which supplies a neutral default for each interface that has no lane bean |

## Lane interfaces (what a lane implements and registers as a Spring bean)

- `OsClassProvider.classify(VmFact, day)`: the windows lane's OS-class ladder (core default: CloudStack guest OS only, `DefaultOsClassProvider.classifyGuestOs` is reusable for ladder step 3).
- `HostCoreProvider.cores(hostId, day)`: physical cores and edition; empty = unknown (an exception row, never zero).
- `UserCountProvider.count(domain, productKey, day)` and `domainsWithSource(productKey)`: the directory lane. Empty = no count.
- `FrozenPeriods.frozenPeriodFor(day)` and `productVersionFrozen(key, version)`: the report lane (final reports) and the billing lane (applied snapshots). Core asks every registered bean.
- `LicensingAlerts.raiseOnSet(key, members, subject, describe)`: a lane's alert subject (transition-only).
- `UsageManager.periodResults(periodKey, Kind, domainIds, productKey)` and `dayClosed(day)`: what report and billing read. Never aggregate days anywhere else.

## Schema

`src/main/resources/org/apache/cloudstack/licensing/schema/spla-{core,windows,directory,report,billing}.sql`, idempotent, applied at start by `SchemaInstaller`, not wired into the upgrade path. Core fills `spla-core.sql` (`spla_product`, `spla_assignment`, `spla_vm_day`, `spla_vm_host_day`, `spla_unit_day`, `spla_domain_day`, `spla_day`, `spla_history`) and ships the lane files empty.

## Seed

`licensing-catalogue-seed.json`: catalogue v1 (11 products) and the four ROOT `internal` exemptions (Q8). Loaded by `importSplaCatalogue dryrun=true|false`; an existing key is skipped, never overwritten.

## Tools

`tools/db_check.sh` applies the schema twice to a disposable MariaDB 10.11 holding the real CloudStack table structures (dumped `--no-data` from the lab), runs the plugin's own sampler SQL as a smoke, and EXPLAINs every statement (`sql_audit.py`, plus `audit_extra.sql` for the StringBuilder-built ones).

## Windows lane (package `windows`, schema `spla-windows.sql`, context `spring-licensing-windows-context.xml`)

| Class | Role |
|---|---|
| `WindowsOsClassProvider` | the OS class ladder (`OsClassProvider`): `spla_vm_class` override, then the legacy VM detail `halo.billing.spla`, then the CloudStack guest OS (`DefaultOsClassProvider.classifyGuestOs`) |
| `VmClassStore`, `HostProfileStore` | dated `spla_vm_class` and `spla_host` rows (ended or withdrawn, never edited; `valid_to` exclusive); `HostProfileStore` is the `HostCoreProvider` |
| `HostSeed` + `host-seed.json` | physical cores read from the hypervisors, offered by `listSplaHosts` as a suggestion for a host without a profile; nothing is written automatically |
| `WindowsReevaluator` | makes a back-dated override or profile effective: rewrites the stored OS class of the VM's days and evaluates the days again, under the sampler's lock, latest 62 days |
| `WindowsAlertEvaluator`, `WindowsAlertScheduler` | alert 126 subjects unknown OS and host cores unknown (transition-only, `LicensingAlerts.raiseOnSet`); ConfigKey `licensing.alert.unknown.os` |
| `LicensingWindowsManagerImpl`, `WindowsViews` | `listSplaVms`, `updateSplaVmClass`, `listSplaHosts`, `updateSplaHost` |

UI: `ui/src/views/licensing/Instances.vue`, `Hosts.vue`, `components/WindowsVmPanel.vue`, `components/OverrideForm.vue`. DB check: `tools/db_check_windows.sh` (needs the lab `cluster` table structure besides core's list). Design: `Docs/Licensing/DESIGN.md` section 18.

## Release notes for integration

- Customer commands (`listSplaAssignments`, `listSplaUsage`) are annotated for Admin, Domain Admin and User and refuse in code unless `licensing.customer.view.enabled` is true for the domain. Dynamic roles may need explicit `role_permissions` ALLOW rules for Domain Admin and User; check in the lab (design step 9) before release.
- `ALERT.LICENSING` (126) is not in `alert.allowed.repetitive.types` (design 10): CloudStack then stores only the first alert per type and zone while one is unarchived. Add it at release if every transition must be stored.

## Directory lane (`licensing.directory`, DESIGN 19)

Entra group counts for `rds.sal` and the Office SALs. `GraphClient` (client credentials, per-tenant token cache, one `$count` call per source, error classes only), `DirectoryManagerImpl` (8 `Spla*Directory*`/`SplaUserCount*` commands, credentials with the secret stored `Secure` and never returned), `DirectoryScheduler` (daily read from `licensing.directory.read.hour.gmt`, only when `licensing.directory.mode=live`), `DirectoryUserCountProvider` (the `UserCountProvider` bean: latest good read, stale when carried, empty when none). Schema `spla-directory.sql`. `tools/db_check_directory.sh` runs the lane's SQL on a real MariaDB (22 checks) and EXPLAINs every statement. Tests use synthetic Graph responses from `src/test/resources/.../directory/graph/`; no live Graph call has been made.
