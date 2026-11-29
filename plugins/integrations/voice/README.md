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
