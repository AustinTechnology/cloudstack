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
| ConfigKeys | `FileSharesConfig` | `fileshares.enabled` (Domain, default false), `fileshares.samba.template`, `fileshares.windows.template`, `fileshares.service.offerings`, `fileshares.disk.offerings` (Zone, empty = nothing allowed), `fileshares.job.timeout`. |
| apidoc | `tools/apidoc/gen_toc.py` | Every command with `FileServer` or `FileShare` in its name is category "File Shares". |

## Extension points for the lanes

Declare a bean in your own `spring-sharedfs-provider-smb-<area>-context.xml`; core finds it by type and fails closed when it is missing.

| Bean type | Lane | Contract |
|---|---|---|
| `FileServerFlavor` | samba, windows | `name()`, `fsType()`, `minCpu()`, `minRamMb()`, `bootstrap`, `render`, `join`, `status`, `parseStatus`. Returns `AgentPayload`s; never talks to the guest. |
| `DesiredStateContributor` | shares, snapshots, identity | `contribute(FileServer, DesiredState)` adds a named section to the desired state. No secret ever goes into it. |
| `GuestAgentChannel` | pve-ext | `ping`, `writeFile`, `exec` through the hypervisor guest agent. Until a bean exists, `createFileServer` is refused ("guest agent channel is not available"). |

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
