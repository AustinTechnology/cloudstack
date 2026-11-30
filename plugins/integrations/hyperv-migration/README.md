# Hyper-V migration plugin — plugin lane

Planning and record management only. No affirmative migration decision is dispatched in this lane. The management-side wire fixture is `src/test/resources/fixtures/synthetic-inventory-request.json`. Its source binding comes only from the saved CloudStack source. Do not provision a node-side source registry or strip the binding to accommodate an older engine.

## Implemented boundaries

- Root-admin source and per-target-cluster node access APIs, with a server-side account-type check as well as API role annotations. Source records optionally reference an existing External cluster UUID for candidate matching; the code never reads extension mapping secrets. Node pins are enrolled as one `CloudStack host UUID=algorithm base64` entry per line. Node SSH addresses are read from the target cluster's host records. The public key and management IPv4 addresses produce a restricted authorized_keys line; test checks every enrolled host's returned engine digest and protocol.
- Fixed-command, public-key-only SSH transport with out-of-band host-key comparison, bounded stdin/stdout, connect/auth/channel deadlines, no shell interpolation, and sanitized errors. Source credentials are resolved on demand, not persisted as job arguments. Node setup assumes the corresponding public/private key pair has been provisioned separately in the vault.
- Inventory v1.2 joins by GUID and saved cluster, VHDX identity/CSV path/size, exact pool and offering tags, and MAC/VLAN/network. Incomplete inventory, ambiguous identity, differencing/shared disks, missing tags or a conflicting tier block planning. Unmanaged disks need a server-owned source binding; there is no client-supplied source tier.
- `createHyperVMigrationJob` requires source, sourcevmguid, nodeaccessid, hostid, answers and dryrun. Only wizard selections are accepted. The server re-reads inventory, placement, node capabilities and target capacity. Each disk pick names a pool UUID and offering UUID. Dry run returns a receipt digest and safe review. Create repeats validation and the engine dry run; a stale digest is refused. Before one `plan(dry_run=false)` call, it commits a unique source-VM claim and local job/history. A lost reply leaves `create_unconfirmed`. Do not retry, import a CLI journal or clear a claim on timeout/archive. There is no automated claim repair or recycling.
- Job readback, a single per-node batched poll every 15 seconds, revisioned decisions, history, attention alerts and record-only archive/restore are implemented. The poller mirrors phase, decision, worker status and hold requirement; it never imports unknown jobs. The job history contains plugin decisions and observed engine transitions, not raw provider text or a complete replica of the engine journal.
- The nine-step Tools wizard shows the selected source disks, per-disk pool/offering, network placement and final review. Create saves a plan, not a running VM. Destructive confirmations default to No.

## Server-side configuration shape (not production setup)

`/etc/cloudstack/management/hvmigrate/` is owned and protected by the operator. `vault.properties` uses `endpoint` (HTTPS OpenBao) and `allowed` (comma-separated exact `UUID:WINRM_PASSWORD`, `UUID:SSH_PRIVATE_KEY` grants). The source UUID selects WinRM; the target **cluster** UUID selects SSH. `ca.pem`, `role-id` and `secret-id` are separate protected files. No browser argument selects an endpoint, file or vault path. No fallback to database passwords. Source inventory currently uses the WinRM account for SMB. A separate SMB credential is not wired.

`schema.sql` creates plugin-owned tables only. `hvmig_tier_catalog` maps exact `storage_pool_tags.id` values to the three tiers; `hvmig_pool_binding` maps an enrolled target and CloudStack pool UUID to a unique engine storage ID. A missing binding is not inferred from a pool or offering name.

For an unmanaged disk, `hvmig_source_disk_pool` binds the saved source UUID, VM GUID and VHD identity to the actual source pool UUID. An administrator must attest these mappings before use. Do not invent a mapping to get an eligible result.

## Boundaries for integration

Use the v1.3 engine (not v1, v1.1 or v1.2): v1.3 adds `target_disks` to the `job` view, which the rehome needs. The source binding is copied from the saved source into each request; the migration key never edits trust metadata. Management-side synthetic checks do not prove live Hyper-V, OpenBao, Proxmox, or a full management-server startup.

Planning accepts only constraints it can verify: managed CSV VHDX paths, simple tagged access VLANs and owner-matched guest networks in the target zone. It conservatively rejects unresolved offering details/strict root-disk coupling, tagged/GPU compute offerings, storage access groups, incompatible dedications, managed backup/affinity constraints, and unrecognised engine warnings. An eligible inventory row is a candidate for review, not proof a target plan will pass. Capacity is observed, not reserved. Material changes invalidate the receipt.

Wired in the integration branch: before `prepare` (and re-checked before `start_cutover` and `finalize`) the core `ExternalInstanceRehomeService.preflight` must return no blockers; a managed VM is held through `MigrationHoldService.acquire` (HA off, drained) before the engine is told anything; an unmanaged VM gets source guards instead. Every provider-writing decision then carries a server-derived `hold_token` (`hvmig:<job uuid>`); the finalize payload comes from the saved plan. After the engine reports `completed` the poller rehomes (managed) or adopts (unmanaged) and releases the hold, restoring the original HA flag last; after `rolled_back` it releases the hold. Both core beans are optional at startup: without them `guardReady` is false and every Yes is refused. The module needs `parent=external-compute` so that the rehome bean is visible. The core tier catalog (`external.migration.storage.tier.catalog`, raw tag to tier) and `hvmig_tier_catalog` (tag id to tier) are configured separately and must agree; a disagreement is refused by the core preflight, not reconciled. See `Docs/HyperVMigration/DELIVERY.md` for what was and was not exercised.

## Focused checks

Run module Maven checks on the dedicated build host. After packaging, `src/test/run-plan-db-smoke.sh` runs the actual Java joins, placement, disk choice and claim transaction in a new MariaDB using a reduced synthetic CloudStack schema. It requires a private loopback-only network namespace, a non-root user, the built test classes, and `MYSQL_CONNECTOR_JAR`. The harness removes its database on exit. `target/synthetic-plan-args.json` contains only the generated synthetic arguments (no credentials), suitable for the engine fake-provider contract check.

## Job status and names in the API

`listHyperVMigrationJobs` returns `status`, one of exactly **In Progress**, **Failed**, **Completed**, **Input Required**, derived server-side in `JobStatus` from the job mirror. The `phase` column stays the detailed state (a rolled-back job shows `rolled_back` there and `Completed` as status). Rules apply top to bottom; the first match wins. "Idle" is the time since the mirror last changed.

| # | Condition | Status |
|---|---|---|
| 1 | phase `CORRUPT` or `finalize_failed` (even if a retry decision is offered) | Failed |
| 2 | phase `create_unconfirmed` (create reply lost) | In Progress for 2 min, then Failed |
| 3 | an answer is in flight (`pending_record_op=decide`) | In Progress |
| 4 | a decision awaits the operator (any decision: prepare, start_cutover, accept_boot, ip_restore, rollback, rollback_cancel, resume_worker, finalize_*, cleanup_ack, ack_finished ...) | Input Required |
| 5 | worker `launching` or `running` | In Progress |
| 6 | worker `lost` or `launch_failed`, no decision | Failed |
| 7 | phase `cancelled` | Completed |
| 8 | phase `completed` or `rolled_back`, `record_state` set (rehome / adoption / HA restore / hold release done), no decision left (cleanup acknowledged) | Completed |
| 9 | phase `completed` or `rolled_back`, `record_state` still empty | In Progress; Failed after 10 min idle (the handover retries each poll) |
| 10 | phase `rollback_requested`, no worker, no decision (unresolved rollback) | Failed |
| 11 | any other phase with worker `stopped` and no decision | Failed |
| 12 | any other phase (`planned`, `creating_target`, `target_created`, `shutdown_requested`, `source_off`, `overlays_ready`, `target_starting`, `boot_check`, `ready`, `finalizing`) with the worker `finished` or unknown and no decision | In Progress; Failed after 10 min idle |

Archive and restore intents do not change the status. `JobStatusTest` covers every phase.

Name fields (the UUIDs stay in the responses; the UI shows the name and keeps the UUID in a tooltip, click to copy): jobs `sourceVmName`, `targetNodeName`, `targetClusterId`, `targetClusterName`; node access `pinnedHosts` (`id`, `name`); targets `hostname` and per storage pool / disk offering `name`; candidates `serviceOfferingName`, `cloudStackVmName`, disk `poolName`, NIC `networkName`; dry-run plans `names` (UUID to name for owner, offering, template, networks, pools, host). `sourceVmName` is recorded when the job is created (`hvmig_job.source_vm_name`); older jobs fall back to the VM name in the saved plan.
