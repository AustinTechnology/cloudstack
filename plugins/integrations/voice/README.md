# Voice plugin (`plugins/integrations/voice`)

Native fork plugin for the top-level **Voice** menu: carrier SIP trunks and numbers (OTW first), ordering and porting, offerings and rating, CDR billing into HaloPSA, PBX provisioning (Yeastar PSE) and deskphones. Design: `Docs/Voice/DESIGN.md` rev 3 (approved 30 Nov 2026); decisions D1-D25 in `Docs/Voice/PLAN.md`.

## Layout

```
voice/
  pom.xml
  src/main/resources/META-INF/cloudstack/voice/{module.properties, spring-voice-core-context.xml, spring-voice-<area>-context.xml (lanes)}
  src/main/resources/org/apache/cloudstack/voice/schema/voice-{core,numbers,ordering,rating,cdr,pbx,phones}.sql
  src/main/java/org/apache/cloudstack/voice/
    core/        manager, VoiceDb, SchemaInstaller, ConfigKeys, providers, assignments, limits, history, jobs, sync scheduler, write guard, alerts, access rules
    core/api/    commands and responses of the core APIs
    spi/         the interfaces lanes implement or call (stubs resolve through core.VoiceServices)
    carrier/     VoiceCarrierDriver, the facet interfaces and neutral DTOs
    carrier/otw/ OtwSession, OtwForms, OtwDataTables, OtwDriver (+ factories each lane implements for its facet)
    yeastar/     YeastarSession (token cache, envelope, TLS pin) and YeastarReads
  tools/         sql_audit.py + db_check.sh + sql_smoke_core.sql: the EXPLAIN audit and the MariaDB smoke
```

## Core section

**What core gives a lane**

| Need | Use |
|---|---|
| Call another lane | `VoiceServices.trunks()/numbers()/offerings()/rating()`; the owning lane declares a bean of the `spi` interface in its own context and core prefers it over the stub |
| Role rules (C, E, E[key]) | `VoiceAccess.requireRead/requireEdit/requireSwitch(domainId, ConfigKey)`; list commands use `mayRead(domainId)` |
| Limits | `LimitService.checkedCreate(domainId, LimitType, delta, () -> create())` (serialised per domain, admins included) |
| Ownership | `AssignmentService.assign/end/owner/resolve`; keys: trunk = `COALESCE(sip_user, carrier_id)`, number = E.164 or range pattern (`6186170507#`), PBX = `voice_pbx.uuid` |
| Vendor writes | `WriteGuard.check(Area, keys)` first (off refuses, dryrun records, live sends and enforces `voice.write.allowlist`) |
| History / jobs | `HistoryService.record(...)`, `JobService.start/step/finish(...)`; payloads pass through `Redact` |
| OTW | a facet factory bean (`OtwFacetFactories.Numbers` etc.) gets the provider's `OtwSession`; reuse the `OtwDriver` static write primitives for DID routing, trunk edit/rotate/add, dialplan assign/delete |
| Streams | `SyncScheduler.register(stream, targets, interval, task)`: one executor per stream, a `GlobalLock` and a cursor row per target |
| Yeastar | `PbxDirectory.get(pbxId)` returns the cached `YeastarSession`; `YeastarReads` for the polled reads |
| Alerts | `VoiceAlerts` (type 122, transitions only) |

Run `tools/db_check.sh` (needs a disposable MariaDB 10.11 container, see the script header) after changing any SQL; it applies the schema twice, smokes the core statements and `EXPLAIN`s every statement sent through `VoiceDb`.

Lanes append their own section below.

## PBX section (card `t_283ddfd4`, DESIGN §17)

Area `pbx/` plus `spring-voice-pbx-context.xml`, `voice-pbx.sql` (`voice_pbx_spec`), `Pbxs.vue` (with the Provision PBX wizard) and `label.voice.pbx.*`. Registering a PBX, updating its credentials and revealing the admin password stay in core.

| Class | Job |
|---|---|
| `PbxSetupFlow` | the `setupVoicePbx` / `configureVoicePbx` steps: VM and port wait, `wizard/initial_setup`, API ready, trunk, extensions, routes, DIDs at OTW. Reads before it writes, resumable, gated by `WriteGuard` |
| `SetupWatchdog` | stops a PSE VM still in setup one hour after it started running (CloudStack state signal, no call to the device) |
| `PbxPoller` | the 5-minute read poll: extension cache, trunk and system reads, PBX health and its alert transitions |
| `YeastarPseApi`, `YeastarPseGateway` | the request bodies of the Yeastar writes, the tokenless wizard call, the first-contact certificate pin |
| `CloudStackVmGateway` | VM state, address and the watchdog's stop (system user, `UserVmService.stopVirtualMachine`) |
| `AdminPassword` | the four-words password (EFF large word list, CC BY 3.0) and the unkept extension secrets |
| `PbxManagerImpl` | the five APIs, the `pbx` and `pbx-watchdog` streams, `voice.pbx.watchdog.*` |

`setupVoicePbx` is synchronous on purpose and starts a background job: CloudStack stores the parameters of async jobs (encrypted) and D18 says the activation code is not stored. Run the PBX tests with `mvn -pl plugins/integrations/voice test -Dtest='Pbx*Test,SetupWatchdogTest'`.

