# Hyper-V migration plugin — development checkpoint

Not deployable as a migration workflow. The management-side wire fixture is `src/test/resources/fixtures/synthetic-inventory-request.json`. Its source binding comes only from the saved CloudStack source. Do not provision a node-side source registry or strip the binding to accommodate an older engine.

## Implemented boundaries

- Root-admin source and per-target-cluster node access APIs, with a server-side account-type check as well as API role annotations. Source records optionally reference an existing External cluster UUID for candidate matching; the code never reads extension mapping secrets. Node pins are enrolled as one `CloudStack host UUID=algorithm base64` entry per line. Node SSH addresses are read from the target cluster's host records. The public key and management IPv4 addresses produce a restricted authorized_keys line; test checks every enrolled host's returned engine digest and protocol.
- Fixed-command, public-key-only SSH transport with out-of-band host-key comparison, bounded stdin/stdout, connect/auth/channel deadlines, no shell interpolation, and sanitized errors. Source credentials are resolved on demand, not persisted as job arguments. Node setup assumes the corresponding public/private key pair has been provisioned separately in the vault.
- Saved source/target lookup; inventory-to-VM GUID and cluster join, ambiguous matches blocked. Candidate eligibility is **always closed** at this checkpoint: current engine inventory lacks the authoritative disk and NIC data required to plan. Target discovery intersects explicit storage ID bindings with host/cluster attachment, status and capacity. Exact-tier selection and plan-local capacity accounting are tested separately, not a wired offering/tenant eligibility service.
- Job-history reads, revisioned decision readback, default-No negative answers, denial of affirmative answers, archive/restore intent before RPC and readback afterward. One `ManagedContextRunnable` poller groups tracked jobs per node; it never adopts external journals. Engine-side `jobs` summaries need decision IDs for poll-driven decision alerts. No working create-job path exists yet. No hold token is minted.
- The Tools view contains enrollment, node test, inventory, nine plan screens and job/History views. It is not an end-to-end tested migration UI.

## Server-side configuration shape (not production setup)

`/etc/cloudstack/management/hvmigrate/` is owned and protected by the operator. `vault.properties` uses `endpoint` (HTTPS OpenBao) and `allowed` (comma-separated exact `UUID:WINRM_PASSWORD`, `UUID:SSH_PRIVATE_KEY` grants). The source UUID selects WinRM; the target **cluster** UUID selects SSH. `ca.pem`, `role-id` and `secret-id` are separate protected files. No browser argument selects an endpoint, file or vault path. No fallback to database passwords. Source inventory currently uses the WinRM account for SMB. A separate SMB credential is not wired.

`schema.sql` creates plugin-owned tables only. `hvmig_tier_catalog` maps exact `storage_pool_tags.id` values to the three tiers; `hvmig_pool_binding` maps an enrolled target and CloudStack pool UUID to a unique engine storage ID. A missing binding is not inferred from a pool or offering name.

## Resume requirements

Engine `41bfc2c402805122046d5207be796d1a98772679` rejects the agreed request fixture (`invalid_arguments`). Its inventory summaries lack inspected CPU, memory, disk identity/path/size and NIC identity; its plan represents one final storage for the entire job. Obtain a versioned producer fixture accepting the saved binding and returning these fields, with per-disk final destination bindings and batched pending-decision IDs. Never use a caller-supplied endpoint, inferred disk order, or client-asserted tier to bridge the gap.

Then finish the authoritative source-disk/volume and network joins, owner/offering/network eligibility, plan dry run and durable job creation, including uncertain create outcomes. Revalidate mappings before preparation/cutover/finalization. The separate integration lane wires the real guard and verifies HA, adoption/rehome and rollback; do not enable affirmative decisions before that.
