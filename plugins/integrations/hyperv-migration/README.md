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

Use the v1.2 engine (not v1 or v1.1). The source binding is copied from the saved source into each request; the migration key never edits trust metadata. Management-side synthetic checks do not prove live Hyper-V, OpenBao, Proxmox, or a full management-server startup.

Planning accepts only constraints it can verify: managed CSV VHDX paths, simple tagged access VLANs and owner-matched guest networks in the target zone. It conservatively rejects unresolved offering details/strict root-disk coupling, tagged/GPU compute offerings, storage access groups, incompatible dedications, managed backup/affinity constraints, and unrecognised engine warnings. An eligible inventory row is a candidate for review, not proof a target plan will pass. Capacity is observed, not reserved. Material changes invalidate the receipt.

Integration owns real hold/drain, HA and ownership readback, revalidation before preparation/cutover/finalization, in-place rehome/adoption and release. `MigrationRecordGuard.rejectUnwiredAffirmative` refuses every Yes; the transport does not allow `decide`. A browser control, engine journal or mere hold-token string is never authority to bypass these boundaries.

## Focused checks

Run module Maven checks on the dedicated build host. After packaging, `src/test/run-plan-db-smoke.sh` runs the actual Java joins, placement, disk choice and claim transaction in a new MariaDB using a reduced synthetic CloudStack schema. It requires a private loopback-only network namespace, a non-root user, the built test classes, and `MYSQL_CONNECTOR_JAR`. The harness removes its database on exit. `target/synthetic-plan-args.json` contains only the generated synthetic arguments (no credentials), suitable for the engine fake-provider contract check.
