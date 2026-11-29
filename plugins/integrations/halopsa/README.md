# HaloPSA integration plugin (`cloud-plugin-integrations-halopsa`)

Native fork plugin that ties HaloPSA (Austin Technology's customer source of truth) to CloudStack. This module is the **core lane**: the foundation the
assets, billing, tickets and provisioning lanes build on. Design: `Docs/HaloPSA/DESIGN.md` (approved 29 Nov 2026), section 13 summarises what is built.

Everything defaults to **off or dry-run**: `halopsa.write.mode=dryrun`, every feature mode key `off`. Nothing writes to Halo until a human sets `live`.

## What core provides

| Area | Where | Notes |
|---|---|---|
| Module wiring | `plugins/pom.xml`, `client/pom.xml`, `META-INF/cloudstack/halopsa/` (`module.properties` `parent=api`) | one Spring file per lane: `spring-halopsa-<area>-context.xml` |
| Schema | `schema/halopsa-core.sql`, `core/schema/SchemaInstaller` | idempotent, applied at start-up; see the append rule below |
| Provider + credentials | `core/ProviderStore`, `add/update/delete/list/testHaloProvider` | secret encrypted (`DBEncryptionUtil`), write-only, never returned or logged; one enabled provider |
| Halo client | `core/client/HaloRestClient` | OAuth client credentials, token cache keyed by (auth url, tenant, client id, sha256(secret)), call budget, 429 backoff, pagination, dry-run switch |
| Single write path | `core/outbox/OutboxWriter` | every write is a `halo_outbox` row: reconcile read, send (live only), readback |
| Dated mapping | `core/mapping/*`, `*HaloCustomerMapping(s)`, UI `HaloPSA > Customer mapping` | rows are ended or voided, never edited; import is dry-run first |
| History | `core/history/HistoryServiceImpl`, `listHaloHistory`, UI `HistoryPanel.vue` | per-object event table |
| Poll framework | `core/sync/SyncSchedulerImpl` | one single-thread executor per stream, `ManagedContextRunnable`, `GlobalLock`, persisted cursor |
| Webhook (skeleton) | `core/webhook/WebhookVerifier`, table `halo_webhook_receipt` | verification only; no endpoint in v1 (polling is the inbound path, P7) |
| Metrics | `core/metrics/*` | embedded `/metrics` on `halopsa.metrics.port` (default 0 = off) with an IP allowlist |
| Alerts | `core/alert/HaloAlertsImpl` | CloudStack alert type 121 `ALERT.HALOPSA`, transition-only, silent on first evaluation |

## Extension points for the other lanes (package `org.apache.cloudstack.halopsa.spi`)

Inject these; do not reach into `core.*`.

| Interface | Implemented by | Use |
|---|---|---|
| `HaloClient` | core | reads only: `get`, `getById`, `page(path, params, listKey, pageSize, CallClass)`. `PagedResult.isIncomplete()` means "do not act on absence" |
| `HaloWriter` | core | `submit(HaloWriteIntent)`: the only write path. Intent = feature, operation, **natural key**, method, path, JSON-array payload, `Reconciler` (read-before-write + readback), object type/id |
| `FeatureModes` | core | `modeFor(Feature)` = lower of `halopsa.write.mode` and the feature key (`halopsa.<area>.mode`, default `off`) |
| `CustomerMappingService` | core | `resolve(ResourceRef, Instant)`, `resolveDays(ref, from, to)` (GMT day, row valid at 00:00 GMT), `forClient`, `clientsForDomain` |
| `HistoryService` | core | `record(...)` per object, never fails the caller |
| `SyncScheduler` | core | `register(stream, Supplier<Duration>, SyncTask)`, `runNow(stream)`; the interval is re-read after every run |
| `HaloAlerts` | core | `raiseOnTransition(key, OK/FAULT, subject, body)` |
| `HaloMetrics` | core | `counter/gauge(name, ..., labels)`; names carry the `halopsa_` prefix |
| `AssetLinks` | assets | `haloAssetId`, `markDirty`, `ensureAsset` (core ships a no-op default, `isDefault()`) |
| `TicketLinks` | tickets | `openOrCorrelate`, `addNote`, `resolve` (no-op default) |
| `BillingQuantities` | billing | `currentQuantities(haloClientId)` (no-op default) |
| `AlertSilencer` | tickets | maintenance windows silence alerts (default never silences) |
| `MappingUsageChecker` | billing | veto `voidHaloCustomerMapping` for a row used by an applied billing line (default never vetoes) |

Consumers of a lane SPI inject the list (`@Inject List<AssetLinks>`) and use the first bean whose `isDefault()` is false.

### Rules a lane follows

1. **Schema:** add only `schema/halopsa-<area>.sql` (area = `assets|billing|tickets|provisioning`): plain `CREATE TABLE IF NOT EXISTS cloud.halo_*` statements, no
   procedures, triggers, views, `DROP`, `ALTER` or `INSERT`; no foreign keys to core CloudStack tables (reference by uuid); validity windows `[valid_from, valid_to)`; UTC.
   The installer splits on a semicolon and drops whole-line `--` comments, so keep comments off statement lines and out of strings. A new column on an existing
   table goes in Java: `SchemaInstaller.addColumnIfMissing(table, column, ddl)` from the lane's `configure()`. Order: core, assets, billing, tickets, provisioning;
   a missing file is skipped. A lane manager that touches its tables in `configure()` calls `SchemaInstaller.installAll()` first (it is idempotent).
2. **Manager:** a Spring bean `extends ManagerBase implements PluggableService, Configurable`, returning only its own commands and ConfigKeys;
   `getConfigComponentName()` = `HaloPsa<Area>`. Declare `halopsa.<area>.mode` (default `off`) there. Never edit core's manager or command list.
3. **Writes:** build a `HaloWriteIntent` with a natural key and a `Reconciler` and call `HaloWriter.submit`. Never call Halo with your own HTTP client. In `dryrun` the
   write is recorded and not sent; in `live` a `POST` is never retried after 5xx/timeout (the row becomes `unknown`; the next attempt re-reads first).
4. **Threads:** background work uses `SyncScheduler.register` (or your own executor with `ManagedContextRunnable`).
5. **Mapping:** resolve through `CustomerMappingService`; unmapped means no asset, no billing detail, no resource-scoped ticket.
6. **Commands:** `@APICommand` with `authorized` roles; give JSON/list `@Parameter`s an explicit `length`; billable/disruptive actions get their own command and an event;
   add `role_permissions` rules for Domain Admin/User commands (they answer "does not exist" until a rule exists).
7. **UI:** your section file `ui/src/config/section/halopsa/<area>.js` (an array of child sections) and `ui/src/views/halopsa/<area>/`; locale keys only under
   `label.halopsa.<area>.*` / `message.halopsa.<area>.*`. The VM "Halo" tab (`views/halopsa/core/ResourceHaloTab.vue`) imports
   `views/halopsa/assets/AssetPanel.vue` and `views/halopsa/tickets/TicketPanel.vue`: core ships placeholders, the lane replaces only its own file.

## Core ConfigKeys

`halopsa.write.mode` (`dryrun`), `halopsa.api.calls.per.minute` (60), `halopsa.api.timeout.seconds` (30), `halopsa.poll.clients.interval` (86400),
`halopsa.poll.salesorders.interval` (300) and `halopsa.poll.tickets.interval` (300) (declared by core, registered by the consuming lane), `halopsa.metrics.port` (0),
`halopsa.metrics.allowed.ips` (`127.0.0.1`). `halo.client.id` (Domain scope) is declared by Site Connections and is only **mirrored** into by the mapping service.

## Tools

`tools/mapping_md_to_json.py CUSTOMER-MAPPING.md [--summary]` converts the mapping document into the JSON rows `importHaloCustomerMappings` reads (dry-run first).

## Build and test

Build on dg-acs-build01 (never on a Mac): `-pl plugins/integrations/halopsa package` (checkstyle runs; the module adds no violations). Unit tests: the Halo client against
a local stand-in serving P0-fixture shapes, mapping windows/precedence, call budget, modes, webhook verification, the Spring wiring.

## Tickets lane (`org.apache.cloudstack.halopsa.tickets`)

Alert-to-ticket rules, dedupe and auto-resolve, maintenance silencing, flood control, inbound ticket status by poll, and the customer portal. Design: `Docs/HaloPSA/DESIGN.md` section 8 and 14. Everything is `off` until `halopsa.tickets.mode` is set; `dryrun` evaluates alerts and records the tickets that would be raised (outbox rows, nothing sent); `live` writes. Customer ticket create and reply are refused unless the effective mode is `live`.

| Piece | Where | Notes |
|---|---|---|
| Rule engine | `tickets/engine/RuleEngine`, `Ports` | pure logic over ports; first enabled matching rule wins; recovery, start-up grace, maintenance, client resolution, correlate-or-create, flood control |
| Rules | table `halo_alert_rule`, `store/SeedRules` | 14 seed rules inserted once when the table is empty; edit with `create/update/deleteHaloAlertRule`; the router-health rule is seeded **disabled** |
| Signals | `source/AlertSource` | `cloud.alert` and error-level `cloud.event` rows past an id watermark (cursor `a=<id>;e=<id>` of stream `halo.tickets.alerts`); no event bus |
| Entities | `source/TargetsJdbc` | VM, host and site connection looked up from the alert text; client through `CustomerMappingService`; internal rules go to `halopsa.tickets.internal.client.id` (12) |
| Recovery | recovery alert (`recovery_json.subject_regex`) or state probe (`host_up`, `vm_running`) | a ticket nobody worked is resolved with a private action; otherwise only a private note (P9) |
| Halo writes | `halo/HaloTicketOps` | all through `HaloWriter`: create keyed by `third_party_id_string` (read-before-write finds an open ticket of the key), actions carry a `[cs:xxxxxxxx]` marker |
| Inbound status | stream `halo.tickets.open` (`halopsa.poll.tickets.interval`) | 25 oldest-polled open links per cycle; closed or deleted in Halo becomes `closed_in_halo`. The webhook receiver stays unbuilt (P7) |
| Portal | `portal/PortalService`, APIs `listHaloTickets`, `listHaloTicketTypes`, `createHaloTicket`, `addHaloTicketReply` | scope = caller's domain through the mapping (customer class only); every ticket read is re-checked against the client set; hidden actions only for root admins; `halopsa.portal.enabled` (Domain scope) is false by default |
| SPI | `TicketLinksImpl`, `MaintenanceSilencer` | `TicketLinks` for the other lanes (shaped by the "Plugin-raised tickets" rule); a global maintenance window silences the plugin's own type 121 alerts |
| UI | `ui/src/config/section/halopsa/tickets.js`, `ui/src/views/halopsa/tickets/` | Support tickets (list, conversation, History), alert rules, maintenance, ticket links, signals; VM Halo tab panel |
| Metrics | `halopsa_signals_total{outcome}`, `halopsa_tickets_raised_total{mode}`, `halopsa_ticket_links_open`, `halopsa_ticket_closed_in_halo_total` | in memory on the management server that runs the stream |

Config keys (component `HaloTicketService`): `halopsa.tickets.mode` (off), `.alert.tick` (60), `.max.per.tick` (20), `.max.per.client.hour` (5), `.startup.grace.seconds` (600), `.internal.client.id` (12), `.source.id` (2), `halopsa.portal.enabled` (Domain, false), `.portal.ticket.types` (33,1), `.portal.visible.ticket.types` (33,1,4,34), `.portal.reply.outcome` (blank).

Role rules to add in the lab (they answer "does not exist" until a rule exists): `listHaloTickets`, `listHaloTicketTypes`, `createHaloTicket`, `addHaloTicketReply` for Domain Admin and User; Read-Only roles get `listHaloTickets` and `listHaloTicketTypes` only. Every other tickets command is Admin-only.

Dry run against a live alert list: `tools/fetch_alerts.py`, `tools/fetch_world.py`, `tools/prep_dryrun.py`, then `mvn -pl plugins/integrations/halopsa test -Dtest=AlertDryRunReportTest -Dhalo.dryrun.input=<file> -Dhalo.dryrun.out=<file>`. `tools/sql_smoke_tickets.sql` runs the lane's SQL on a disposable MariaDB with stand-in CloudStack tables.

## Billing lane

`org.apache.cloudstack.halopsa.billing` (design: `Docs/HaloPSA/DESIGN.md` section 16). SKU map (CloudStack meter to Halo catalogue item), monthly per-client aggregation from `cloud_usage` honouring the dated mapping per GMT usage day,
quantity sync (subscription SKUs, quantity on the last usage day) and metered lines (average over the period) on **claimed** Halo recurring-invoice lines only, with the run lifecycle
create (preview) > approve > apply (dry-run first) > readback, correction runs, History, and the exceptions (unmapped usage, VMs without CPU/memory) in the run totals. Key `halopsa.billing.mode` is `off` by default;
a live apply is refused while `halopsa.billing.legacy.retired` is `false`. `billing.engine` has no CloudStack dependency; `tools/billing-preview/` runs it on a read-only export of production data.
Seed SKUs: `tools/billing_sku_seed.json`.
