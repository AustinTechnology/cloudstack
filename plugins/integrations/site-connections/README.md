<!--
Licensed to the Apache Software Foundation (ASF) under one
or more contributor license agreements.  See the NOTICE file
distributed with this work for additional information
regarding copyright ownership.  The ASF licenses this file
to you under the Apache License, Version 2.0 (the
"License"); you may not use this file except in compliance
with the License.  You may obtain a copy of the License at

  http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing,
software distributed under the License is distributed on an
"AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
KIND, either express or implied.  See the License for the
specific language governing permissions and limitations
under the License.
-->

# Site Connections

Customer site data services from carrier APIs (Internet, MPLS, L2), each owned by a CloudStack domain. They appear under **Network → Site Connections**, with Connection Providers alongside. The first carrier is Aussie Broadband Carbon; Vocus and Virtutel can be added as further `SiteConnectionDriver` beans.

## What it does

- **Sync:** a carrier account (`addSiteConnectionProvider`) is read every `site.connection.sync.interval` minutes (default 15; 0 disables), or on demand with `syncSiteConnections`. Services that disappear from the carrier are marked closed and removed from the list.
- **Ownership:** a carrier tag equal to a domain name (case-insensitive) assigns the connection to that domain. If the tags match no domain or more than one, the connection stays unassigned, with the reason in `assignmentnote`. `assignSiteConnection domainid=…` overrides the tags; without `domainid` it returns the connection to tag-based assignment.
- **Visibility:**
  - Root admins see everything, including unassigned connections (`unassigned=true`).
  - Domain admins see their domain and its children.
  - Users see their own domain.
- **Diagnostics:** `listSiteConnectionActions` returns what the carrier offers for the service now. With Carbon this depends on technology, for example loopback, line state, NTD/UNI-D/DPU status, port and device resets, and checking or kicking the session.
  - Actions that do not interrupt the service run with `runSiteConnectionTest`.
  - Actions that interrupt it (kick, port and device resets, stability profile) run only with `resetSiteConnection`, so roles can be given one without the other.
  - Both are async. They wait up to `site.connection.action.timeout` seconds (default 300) for the carrier's result, and record the run in `listSiteConnectionJobs`.
- **Plans (admin):**
  - `listSiteConnectionPlans` returns the current plan and the speed tiers available.
  - `changeSiteConnectionPlan` requests a tier change.
  - `cancelSiteConnection closedate=… reason=…` cancels the service at the carrier.
  - Technology upgrades (for example FTTN to Fibre) need NTD and appointment data and stay in the carrier portal. Carbon refuses API plan changes on NBN Enterprise Ethernet.
- **`halo.client.id`:** a domain-scoped setting that records the domain's HaloPSA client.

## Carbon notes

- Login is `POST /login` with a dedicated API user (no interactive 2FA). The bearer token lasts a year and is cached per URL and credential. Carbon rate-limits logins ("Too Many Attempts").
- The password is stored encrypted (`@Encrypt`) and never returned.
- Speeds come from `tc4_download`/`tc4_upload` (kbps). Enterprise Ethernet speed is `low_cos + high_cos` (symmetric).
- `network_type` maps as `internet` → INTERNET, `mpls` → MPLS, `layer2` → L2.

## Schema

`schema.sql` (in this module's resources) is applied idempotently when the manager starts. It is fork-only and not part of the CloudStack upgrade path. Tables: `site_connection_provider`, `site_connection`, `site_connection_job`.
