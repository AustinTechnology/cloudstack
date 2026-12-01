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

## CDR section

Package `cdr/` (+ `carrier/otw/OtwCdr`, `spring-voice-cdr-context.xml`, `voice-cdr.sql`, `ui/src/views/voice/Usage.vue`). Design: DESIGN §6.1–6.2, §6.6–6.12; as built: §16.

| Piece | Class |
|---|---|
| OTW CSV paths (date export, uninvoiced, invoice, statement, recurring) | `OtwCdr` |
| Hourly import, coverage per carrier date, catch-up | `CdrIngest`, `CdrImporter` |
| Attribution (sipauth, divert DID, caller ID, source or dialled DID) | `CdrAttributor`, `DbCdrLookups` |
| Rating pass, allowance pools, usage totals, international alert | `CdrRating` |
| Invoice reconciliation and true-ups | `CdrReconciler` |
| Readiness, snapshots, apply/freeze, Halo rows | `CdrBilling`, `BillingMath`, `VoiceMeterSource` |
| API for the Usage page | `VoiceCdrManagerImpl` and `cdr/api/**` |

Pure logic is tested in `CdrLogicTest` and `CdrReconcileFixtureTest` (real 4 November rows, masked); the SQL has no DB-backed Java test, so after changing a statement re-run the lane's smoke and `EXPLAIN` over a disposable MariaDB (see DESIGN §16.4).
## Numbers section (`numbers/`, lane card `t_3748ec59`)

SIP and Teams trunks, DIDs and their destinations, dialplans, emergency (IPND) locations and call flows. Design: `Docs/Voice/DESIGN.md` section 13.

| Piece | Where |
|---|---|
| OTW facets | `carrier/otw/OtwNumbers` (trunks, registrations, DIDs, dialplans, IPND, call flows) and `OtwTeams`; the shared write rules stay in `OtwDriver` |
| Cross-lane interfaces | `VoiceTrunkServiceImpl` (create, find, fetchPassword) and `VoiceNumberServiceImpl` (route, assignDialplan, findOwner, ratingTrunk) |
| Logic | `NumbersOps` (trunks, Teams, the write template), `NumbersRouting` (DIDs, destinations, dialplans), `DestinationRules` (rule E and the PSTN whitelist), `NumbersSync` (eight streams), `NumbersStore` (JDBC) |
| API | `VoiceNumbersManagerImpl` plus 22 commands under `numbers/api/command`; synchronous, because a secret must not reach an async job result |
| Schema | `voice-numbers.sql`: `voice_trunk`, `voice_did`, `voice_did_trunk`, `voice_dialplan`, `voice_ipnd_location`, `voice_callflow`; no password column anywhere |
| UI | `views/voice/Trunks.vue`, `Numbers.vue`, `DestinationEditor.vue`, `Dialplans.vue` |
| SQL checks | `tools/db_check_numbers.sh` (schema twice, smoke, load, `EXPLAIN` of every numbers statement) with `sql_smoke_numbers.sql` and `sql_load_numbers.sql` |

Writes obey `voice.numbers.mode` (`off` refuses, `dryrun` records a `voice_job` and sends nothing, `live` sends) and the lab allowlist keys `trunk:<sipUser>`, `did:<number>`, `dialplan:<id>`, `teams:<id>`, plus `trunk:new`, `dialplan:new` and `teams:new` for creates.
## Ordering section (card `t_bffca4f9`, DESIGN §14)

Area `ordering/` plus the OTW facets `carrier/otw/OtwOrdering` and `OtwPorting`, `spring-voice-ordering-context.xml`, `voice-ordering.sql` (`voice_order`, `voice_port`), `Order.vue`, `Porting.vue` and `label.voice.ordering.*`.

| Class | Job |
|---|---|
| `OtwOrdering` | suburb and location search, free quotes (geographic, 1300, 1800, mobile at the carrier only), the one billable `confirm` POST (never retried; only the three known confirm addresses are ever posted) |
| `OtwPorting` | read-only port lists and the details page; copies the portal's labels only, never the PAF's personal fields |
| `OrderFlow` | quote, order (claim once, reprice, guard, confirm, find numbers, assign, route, check IPND), finish-order, cancel number |
| `PortFlow` | the 15-minute mirror, status events, completion for a linked port |
| `OrderingManagerImpl` | the nine APIs, the `ports` stream, History/Jobs hooks |
| `NumberKeys` | the portal's number and range strings to assignment keys (`6186170507#`) |

Mobile numbers are not offered: `quoteVoiceNumbers` refuses `kind=mobile` and `Order.vue` has no such option. Run the ordering tests with `mvn -pl plugins/integrations/voice test -Dtest='Order*Test,Otw*Test,PortFlowTest,NumberKeysTest'`.
## Rating lane (`rating/`, `voice-rating.sql`, `Offerings.vue`)

| Piece | Where |
|---|---|
| Pure engine (categorise, per-second charge, flagfall, rate/markup, plans, allowance split) | `rating/engine/RatingEngine` (no database, no clock); `RateCard`, `RateRow`, `CategoryRule`, `OfferingRules` |
| SPI beans | `VoiceRatingManagerImpl` implements `VoiceOfferingService`, `VoiceRatingService` and `ResourceOwnerResolver` (`offering`) |
| Admin API | `create/update/deleteVoiceOffering` (`sourceofferingid` = Copy), `listVoiceOfferings`, `changeVoiceTrunkOffering`, `listVoiceTrunkOfferings`, category rule CRUD, `testVoiceRating` |
| Seed | `voice-rating.sql`: the PAYG and Unlimited offerings and 15 category rules, inserted only into empty tables |
| Check | `tools/db_check_rating.sh` (disposable MariaDB 10.11): schema twice, smoke, seed dump diffed against `src/test/resources/rating/*.tsv`, `EXPLAIN` audit |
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

