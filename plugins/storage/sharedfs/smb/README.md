# Managed File Shares (SMB gateway shared filesystem provider)

Core lane of the Managed File Shares feature (`Docs/FileShares/DESIGN.md` rev 4, approved 2 Dec 2026): a `SMBGATEWAY` provider for the 4.23
SharedFS framework. A **file server** is one gateway VM plus one data disk on the customer's network, holding SMB shares, joined to the
customer's AD. v1 flavour is `samba`; the `windows` flavour plugs into the same SPI if the Samba fidelity spike fails.

Package `org.apache.cloudstack.storage.sharedfs.smb.core`. Area lanes (identity, shares, snapshots, health, samba, windows) add their own
packages and Spring contexts next to it and touch no core file except the append-only lists named below.

## What core provides

| Piece | Class | Notes |
|---|---|---|
| Provider | `SmbGatewaySharedFSProvider`, `SmbGatewaySharedFSLifeCycle` | Protocol SMB, filesystems BTRFS/NTFS, generic `createSharedFileSystem` refused. Lifecycle extends the stock one (start/stop/expunge/redeploy/resize are the stock VM operations). |
| Authorisation hook | `FileSharesAccess.authorize` via `authorizeOperation` | The DESIGN 9.1 role table and the `fileshares.enabled` key applied to every stock mutating call on a file server. Root admin and the system account (GC) always pass. |
| Commands | `createFileServer`, `listFileServers`, `updateFileServer`, `listFileServerHistory`, `listFileServerJobs` | `createFileServer` extends `CreateSharedFSCmd`; validation runs before any row is written. |
| Schema | `schema/fileshare-core.sql` | `fileshare_server`, `fileshare_job`, `fileshare_event`; `CREATE TABLE IF NOT EXISTS` only, applied at start by `SchemaInstaller`. Lane files `fileshare-{shares,snapshots,identity,health}.sql` are applied when present. |
| Jobs | `FileServerAgent.run`, `JobStore` | One job per piece of guest work, serialised per server, states Running/Completed/Failed/TimedOut, swept every 5 minutes. |
| Credential handling | `JobStore.start(..., secret)`, `FileServerAgent.executeWithSecretFile`, `Redact` | A transient secret is encrypted into `fileshare_job.secret_enc`, never into `request_json` or `async_job`, never listed, written into the guest as a 0600 tmpfs file and deleted after the command, wiped when the job ends and at the latest after 1 h. The parameter must be named `password` (already masked by `ApiServlet` and `StringUtils.cleanString`). |
| History | `HistoryStore` | `fileshare_event`, listed by `listFileServerHistory`; recording never fails the operation. |
| Alert 127 | `FileSharesAlerts` | `ALERT.FILE.SHARES`; `raiseOnTransition` never alerts on the first evaluation of a key. |
| ConfigKeys | `FileSharesConfig` | `fileshares.enabled` (Domain, default false), `fileshares.samba.template`, `fileshares.windows.template`, `fileshares.service.offerings`, `fileshares.disk.offerings` (Zone, empty = nothing allowed), `fileshares.job.timeout`, `fileshares.restore.timeout` (restore jobs, default 14400 s), `fileshares.gateway.pool` (Zone, default `fileservers`: Proxmox pool every gateway is put into at create, the only place the extension token holds the guest-agent privileges). |
| apidoc | `tools/apidoc/gen_toc.py` | Every command with `FileServer` or `FileShare` in its name is category "File Shares". |

## Extension points for the lanes

Declare a bean in your own `spring-sharedfs-provider-smb-<area>-context.xml`; core finds it by type and fails closed when it is missing.

| Bean type | Lane | Contract |
|---|---|---|
| `FileServerFlavor` | samba, windows | `name()`, `fsType()`, `minCpu()`, `minRamMb()`, `bootstrap`, `render`, `join`, `status`, `parseStatus`. Returns `AgentPayload`s; never talks to the guest. |
| `DesiredStateContributor` | shares, snapshots, identity | `contribute(FileServer, DesiredState)` adds a named section to the desired state. No secret ever goes into it. |
| `GuestAgentChannel` | agent-channel | `ExtensionGuestAgentChannel` (package `channel`, own Spring context): `ping`, `writeFile`, `exec` as the extension instance actions `guestping`/`guestfilewrite`/`guestexec`, sent by `ExtensionsManager.runInstanceGuestAction`; needs the extension detail `instanceguestagentsupported=true`. Files and stdin ≤ 46080 bytes; an exec longer than 600 s resumes the same process by pid; secrets only as the base64 `content`/`stdin` parameters (masked in the command log). Without the bean `createFileServer` is refused ("guest agent channel is not available"). |

Run guest work through `FileServerAgent.run(serverId, kind, requestJson, userId, secretOrNull, body)`. Write History with
`HistoryStore.record`, directory state with `FileServerStore.updateDirectory`, status with `FileServerStore.updateStatus`, alerts with
`FileSharesAlerts`. Own your commands in your own `PluggableService` manager and your own `schema/fileshare-<area>.sql`.

Append-only shared files: `en.json`, this README. `plugins/pom.xml` and `client/pom.xml` are core's.

## Release notes for the integration card

* Add `ALERT.FILE.SHARES` (type 127) to `alert.allowed.repetitive.types`, or CloudStack stores only the first alert per type and zone.
* Read the production role permissions before release: 4.23 default roles can expose plugin user commands without an explicit rule. The five core
  commands are listed with `authorized={Admin, ResourceAdmin, DomainAdmin}` (create, update) or all roles (the lists); enforcement is in code.
* Dark by default: `fileshares.enabled` false everywhere and empty template and offering allow lists create nothing.
* `filesystem` is inherited from `createSharedFileSystem` as a required parameter. For `createFileServer` it must be the flavour's own
  (`btrfs` for samba, `ntfs` for windows) and is validated against it. Making it optional is a one-line change in core's `CreateSharedFSCmd`
  if the UI wizard prefers not to send it.
* With database encryption off, `secret_enc` holds the plain text for the life of a job (at most 1 h). Production encrypts.

## Core changes outside this module

`SharedFS` enums (`Protocol.SMB`, `FileSystemType.BTRFS/NTFS`); `SharedFSProvider` default methods `getProtocol`, `getSupportedFileSystemTypes`,
`isGenericCreateAllowed`; `SharedFSLifeCycle.Operation`, `authorizeOperation` and `onExpunge` (default no-ops, so the NFS provider is unchanged);
`SharedFSServiceImpl` calls them (nine hook call sites, the operation decided before any write); `SharedFSProviderType.SMBGATEWAY`.

## Identity lane (package `...smb.identity`)

`joinFileServerDomain`, `leaveFileServerDomain`, `testFileServerDomain`; `schema/fileshare-identity.sql` (`fileshare_directory`: admin group and the last test); the
`directory` section of the desired state through `DirectoryDesiredStateContributor`. Context `spring-sharedfs-provider-smb-identity-context.xml`. The two guest-agent
actions the flavour SPI has no method for (`preflight`, `leave`), their files and output are specified in `DirectoryAgentCommands` and in `Docs/FileShares/DESIGN.md` 6.7.

## Shares lane (package `...smb.shares`)

`createFileShare`, `listFileShares`, `updateFileShare`, `deleteFileShare`; `schema/fileshare-shares.sql` (`fileshare_share`); the `shares` section of the
desired state through `SharesDesiredStateContributor`. Context `spring-sharedfs-provider-smb-shares-context.xml`. The contract the samba agent implements
(desired-state `shares` section with `items` and `remove`, per-share status entries, the `dfree` rule) is in `Docs/FileShares/DESIGN.md` 5.1.

## Snapshots lane (package `snapshots`, DESIGN 8.1, 8.2)

Six commands (`FileServerSnapshotServiceImpl`): `createFileServerSnapshot`, `deleteFileServerSnapshot`, `restoreFileShareFromSnapshot` (async, so the portal
never waits on the guest), `listFileServerSnapshots`, `listFileServerSnapshotPolicy`, `updateFileServerSnapshotPolicy` (sync). Previous Versions in
Explorer is the only file-level restore; restore copies a share or a folder into a new `Restored-YYYYMMDD-HHMMSS` folder and never rolls back.

* **Schedule:** one single-thread executor (`FileShares-Snapshots`, `ManagedContextRunnable`) ticks every minute, asks each ready file server whether a slot
  is due (`SnapshotSchedule.due`: one attempt per slot, none for slots before the server existed, one catch-up snapshot after a management server downtime)
  and runs the due ones one after another. A server without a stored policy uses the default: weekdays 07:00, 12:00, 17:00 AWST, keep 15 plus 4 weekly.
* **Retention** (`Retention`): scheduled snapshots only, manual ones are never pruned. A scheduled snapshot is kept when it is among the newest `keephourly`,
  or the last of one of the newest `keepdaily` days, or the last of one of the newest `keepweekly` weeks (ISO week, policy time zone). The total is capped by
  `fileshares.snapshot.max.keep` (Domain, default 60) and never above 64.
* **Agent contract** (`AgentCliSnapshotCommands`, or a flavour bean that also implements `SnapshotCommands`): `/usr/local/sbin/fileshare-agent snapshot
  create|delete|restore` as an argument vector, JSON on stdout. The agent never snapshots or deletes on its own. The `snapshots` section of the desired state
  (`SnapshotsDesiredStateContributor`) gives it `snapdir`, the token `format` and the policy for status only.
* **Tables** (`schema/fileshare-snapshots.sql`): `fileshare_snapshot`, `fileshare_snapshot_policy`. Reads `fileshare_share` (shares lane) for restore.
* **Alert 127:** two consecutive failed scheduled snapshots (`snapshot:<server uuid>` through `raiseOnTransition`, so never on the first evaluation after a restart).
* The health lane's `fileshares_snapshot_last_success_timestamp` is `SnapshotStore.lastSuccess(serverId)` (newest ready snapshot of any kind).

## Health lane (DESIGN 9.4)

Package `...smb.health`, context `spring-sharedfs-provider-smb-health-context.xml`. `FileSharesHealthManager` polls each running gateway with
`FileServerAgent.refreshStatus` (not a job: no `fileshare_job` rows), raises alert 127 on transitions through `FileSharesAlerts` (`down:`, `directory:`,
`capacity:` keys; never on the first evaluation, "Recovered" on the way back) and serves Prometheus `/metrics` on `fileshares.metrics.port` (0 = off) to
`fileshares.metrics.allowed`. Other lanes add gauges and alert conditions by declaring a `HealthContributor` bean. Keys: `fileshares.health.interval`,
`fileshares.health.down.failures`, `fileshares.capacity.alert.percent`, `fileshares.metrics.port`, `fileshares.metrics.allowed`. The flavour should report
`smb_sessions` (a number) in its status JSON for `fileshares_smb_sessions`.

## Samba lane (flavour `samba`, package `...smb.samba`)

`SambaFlavor` is the `FileServerFlavor` bean of the `samba` flavour (Debian 13 gateway, Samba on a btrfs data disk). The in-guest agent
(`src/main/resources/.../samba/fsagent.py`, Python 3, one file) is shipped by the flavour on every bootstrap and converge; the template is plain
Debian + Samba (`template/samba/`, recipe in its README). Agent command line and file paths for other lanes: `SambaAgent`. Fidelity spike results:
`Docs/FileShares/S1-RESULTS.md`; as-built notes: DESIGN §3.4.1. The agent's pure parts have python unit tests
(`src/test/python`, run by `SambaWiringTest` where python3 is installed): `python3 -B -m unittest discover -s src/test/python`.

## Release fixes (2 Dec 2026, Damian's approval conditions)
- External action payload files are created 0600 in the create call itself (`ExternalPathPayloadProvisioner.writePayloadFile`), so a guest-agent secret is never readable by another local user, not even briefly.
- A restore's `Restored-<ts>` folder gets the share root's inheritable permissions (as if made in Explorer) before anything is copied into it; copied files keep their own ACLs.
- Restore jobs have their own timeout, `fileshares.restore.timeout` (default 4 h); everything else keeps `fileshares.job.timeout`.
- The File Servers menu is hidden from customers of a domain with `fileshares.enabled=false`: `FileSharesMenuApiChecker` (module `sharedfs-provider-smb-api`, parent `api`) leaves `listFileServers` out of their `listApis`. It never refuses a call; root admins are not affected.
- Gateways are put into the zone's `fileshares.gateway.pool` (extension `setpool`) right after deployment. The extension token's guest-agent role (`VM.GuestAgent.FileWrite`, `VM.GuestAgent.Unrestricted`) is granted only on that pool, and the extension's `guestfilewrite`/`guestexec` refuse guests outside it. Proxmox setup per cluster: `pveum role add CloudStackGuestAgent --privs VM.GuestAgent.FileWrite,VM.GuestAgent.Unrestricted`, `pvesh create /pools --poolid fileservers`, then on `/pool/fileservers` grant the user and the token **both** `CloudStackGuestAgent` and `CloudStackExtension`: an ACL on the pool path replaces the `/` ACL on that path, so without the second role `setpool` gets 403 `Pool.Allocate` (lab, 2 Dec 2026). Pool members keep the `/` privileges either way. A Veeam pool-based backup offering moves a VM to the customer's pool, which would take a gateway out of `fileservers`: do not assign one to a gateway until that is resolved.
