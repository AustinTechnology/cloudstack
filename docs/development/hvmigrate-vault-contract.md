# Hyper-V migration vault credential contract (v1)

Status: implementation contract for isolated development only. BUILD.md is authoritative; this document does not authorize production deployment, use of live mappings, or migration.

## Boundary and identifiers

The management server is the only vault client. Callers persist and submit opaque, allowlisted references, never credential material, Vault paths, namespaces or endpoint URLs. The operator configures one fixed HTTPS endpoint and one trusted CA bundle out of band; TLS hostname and chain verification are mandatory. Redirects are rejected. No caller-controlled URL/path is accepted.

Canonical references are `hvmigrate/<source-id>/winrm`, `hvmigrate/<source-id>/smb` (optional), and `hvmigrate/<target-cluster-id>/ssh`. Source IDs and target IDs are CloudStack-owned opaque UUIDs, not arbitrary path fragments. SMB defaults to the source's WinRM identity when no separate SMB reference is configured. Each Hyper-V source has a dedicated service account; each target cluster has a distinct SSH private-key reference. Host-key pinning and forced-command setup are separate target controls and are not supplied by this resolver.

## Typed API

`CredentialResolver.resolve(CredentialRef ref): ResolvedCredential` is server-side only. `CredentialRef` is a validated value containing a `CredentialKind` (`WINRM_PASSWORD`, `SMB_PASSWORD`, `SSH_PRIVATE_KEY`) and a CloudStack-owned resource UUID. The resolver maps the tuple through a fixed allowlist to a KV v2 mount/path; the caller cannot supply a raw vault path. `ResolvedCredential` exposes a short-lived, in-memory character/byte view only to the immediate transport adapter. Its fields are excluded from default Gson serialization, and `toString()` is redacted. Only trusted transport adapters may use its void callback. The callback copy is wiped on return and the owned buffer on close. This does not prevent a trusted consumer making its own copy or erase immutable HTTP/JSON strings from JVM memory. Do not pass resolved credentials to persistence, DTOs, loggers, or general serializers.

Failures are typed, content-free (`CONFIGURATION`, `NOT_FOUND_OR_DENIED`, `UNAVAILABLE`, `TLS_FAILURE`, `INVALID_RESPONSE`). Do not include request/response bodies, tokens, URLs with credentials, or secret values in exceptions, logs, events, async parameters, job history, argv, environment, API/UI responses, or serialized DTOs. Fail closed; never inline-fallback. Do not retry credential reads automatically beyond bounded transport retries (default zero).

## Auth and scope

The server uses a dedicated non-root OpenBao identity. Its policy grants read only to the migration KV v2 data subtree and only the required metadata operations if the client needs them; no list, write, delete, destroy, sudo, sys, or policy-management capability. Authentication material is provisioned to the management-server secret store by the operator, never passed by an API caller. Lab uses a narrowly scoped AppRole; production auth method, credential delivery, renewal, and recovery custodian must be explicitly approved before deployment.

KV v2 read is allowed only for references in the allowlist and retrieves the exact version-current secret. No listing, enumeration, dynamic secret issuance or secret writes are part of this contract. Rotation is staged: provision replacement credentials, validate access in a dedicated canary, atomically update the reference's secret version/value, verify new transport auth, then revoke old credentials. Revoke/rollback is operator-controlled, audited without values, and must not silently disable a running job's safety hold.

## Extension response protection

All `listExtensions` extension-level details and nested resource-mapping details are response DTO boundaries. Secret-shaped keys (password, secret, token, private key, credential) are masked on output regardless of `details=all`; API responses must never expose plaintext. Secret consumers resolve references just-in-time through the server-side resolver and may not depend on retrieving mapping values through `listExtensions`. Masking is not encryption-at-rest and does not mitigate privileged database or management-server access.

## Lab / release gates

Use only disposable synthetic values and an isolated, TLS-enabled, non-dev OpenBao instance with initialized/unsealed state, restricted policy and non-root auth. Prove an allowed scoped read, denied sibling path, invalid issuer/CA and transport failure, plus response JSON masking. Remove ephemeral root/unseal/recovery material and lab state after every run. Production readiness additionally requires named credential custodians, independent recovery-key custody, endpoint/CA change control, management-server auth-material permissions, backup/recovery test, rotation owner and revocation authority; unresolved gates block deployment.
