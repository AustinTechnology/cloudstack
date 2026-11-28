# Billing preview harness (read-only)

Builds a billing preview from a **read-only export** of production data, with the production engine (`PreviewBuilder`), without a CloudStack database or a management server.

1. `collect_cs.py YYYY-MM` exports domains, VMs, OS types, service offerings and one GMT usage day at a time (`listUsageRecords`, signed GETs, credentials from `austin-mcp-secrets/cloudstack.env`).
2. `collect_halo.py` exports every Halo recurring invoice with lines and the client names (token call plus GETs, credentials from `austin-mcp-secrets/halopsa.env`).
3. `tools/mapping_md_to_json.py CUSTOMER-MAPPING.md > map.json` and `billing_sku_seed.json` copied as `sku.json`.
4. On the build VM: `mvn -o -pl plugins/integrations/halopsa test -Dtest=PreviewHarnessRun -Dhalo.preview.dir=<dir> -Dhalo.preview.period=YYYY-MM [-Dhalo.preview.through=YYYY-MM-DD]`
   (`through` previews a month to date; a real run never does). Writes `out/preview-full-*` (private) and `out/preview-redacted-*` (client ids only, no names, prices or resource ids).
5. `crosscheck.py YYYY-MM LAST_DAY` recomputes the per-client quantities independently (no shared code) and compares.

The mapping rows are treated as valid for the whole period (`-Dhalo.preview.mapping.from`, default 30 days before the period): the real mapping is dated 29 Nov 2026.
Volume usage rows have no VM id in the API export, so they are attributed by domain (the management-server reader uses `vm_instance_id`).
