# Native Cloudflare DNS provider for Apache CloudStack 4.23.0.0

This module calls the Cloudflare v4 API directly. It does not run a proxy or depend on PowerDNS. Deploy matching CloudStack API, management-server and UI builds; the plugin JAR alone cannot add the new enum, import binding, record ID, or edit command to an unmodified 4.23 server. Integrate the source patch with your actual management branch before packaging.

## Use

1. Create a Cloudflare API token restricted to the intended account and zones, with Zone Read and DNS Edit. Never put the token in the account URL or in logs. At least one accessible zone is required to validate the connection.
2. As a CloudStack root admin, add a private DNS Server, choose **Cloudflare**, and enter its account ID and token. Each account has a separate registration. The server URL identifies the account (`https://api.cloudflare.com/client/v4/accounts/<account-id>`); requests only go to the fixed Cloudflare API origin. Rotate the token by editing the DNS Server. An account cannot be switched in place.
3. In DNS Zones select that server and enter an existing zone's name. CloudStack verifies the account and pins the Cloudflare zone ID in the existing `external_reference` column. No DNS zone or delegation is created or modified. The account may have different nameservers per zone. No server-level nameserver pair is required.
4. The Records tab lists current Cloudflare records. Add sends one `POST` for one value, including when sibling records have the same name/type. **Edit** changes the selected record's value and TTL with `PATCH` to its exact zone and record IDs. New A/AAAA/CNAME records default to DNS-only. Edits leave proxy flags, comments, tags and siblings alone. The provider reads the record back after a successful write. Use TTL `1` for Cloudflare Auto; other TTLs are subject to Cloudflare plan and proxy restrictions. A refresh shows changes made in the Cloudflare dashboard.

API equivalents: `createDnsZone existing=true`, `listDnsRecords`, `createDnsRecord value=...` and `updateDnsRecord externalid=... name=... type=... value=... ttl=... dnszoneid=...`. The edit API checks access to the local zone before resolving the server and verifies the zone/account and record identity before submitting. Editing keeps owner name and type fixed. Select **unmanage** to unlink a zone locally, not delete it from Cloudflare.

## Boundaries

- Uses real-time provider reads; no scheduled copy or destructive reconciliation. Import is by explicit zone name, not bulk account discovery. Display/write scope is CloudStack's eight types: A, AAAA, CNAME, MX, TXT, SRV, PTR, NS. Types outside that list stay untouched in Cloudflare.
- No remote zone create/delete, record deletes, automatic VM registration, or proxy-status editor in this implementation. TXT values containing commas should use the scalar `value` parameter. Use Cloudflare for features not represented by CloudStack.
- A lost write acknowledgement or failed read-back is an unknown outcome: refresh before retrying. The provider does not offer compare-and-swap against concurrent dashboard edits to the same record. Listing is paginated and not a transactionally consistent snapshot under concurrent changes.
- No production credentials, DNS changes, package installation, or management-server restart are needed to build the code.

## Build

From the 4.23.0.0 tree with the patch applied and JDK 17/Maven installed: `mvn -pl plugins/dns/cloudflare -am package -DskipTests`. The distribution's normal client and UI packaging steps are required for deployment. Do not install only this JAR on a stock management server.
