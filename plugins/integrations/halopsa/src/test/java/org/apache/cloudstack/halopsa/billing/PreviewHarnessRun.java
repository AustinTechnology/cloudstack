// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.
package org.apache.cloudstack.halopsa.billing;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.cloudstack.halopsa.billing.engine.Attribution;
import org.apache.cloudstack.halopsa.billing.engine.ClientSkuQty;
import org.apache.cloudstack.halopsa.billing.engine.DetailRow;
import org.apache.cloudstack.halopsa.billing.engine.LinePlanner;
import org.apache.cloudstack.halopsa.billing.engine.Period;
import org.apache.cloudstack.halopsa.billing.engine.PlannedLine;
import org.apache.cloudstack.halopsa.billing.engine.PreviewBuilder;
import org.apache.cloudstack.halopsa.billing.engine.RiSnapshot;
import org.apache.cloudstack.halopsa.billing.engine.Sku;
import org.apache.cloudstack.halopsa.billing.engine.UsageRow;
import org.apache.cloudstack.halopsa.core.mapping.MappingResolver;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.ResourceRef;
import org.apache.cloudstack.halopsa.spi.Resolution;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.junit.Assume;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * Offline preview harness, not a unit test: it runs only with {@code -Dhalo.preview.dir=<dir>}. It feeds the production engine
 * ({@link PreviewBuilder}) with a read-only export of production CloudStack usage and Halo recurring invoices (see tools/ in the evidence directory) and writes the
 * preview, once complete (local, private) and once redacted (client ids, no names, prices or resource identifiers).
 * Inputs in {@code <dir>}: {@code <period>/usage.jsonl,domains.json,vms.json,ostypes.json}, {@code halo/recurring_invoices.json,clients.json}, {@code map.json}, {@code sku.json}.
 */
public class PreviewHarnessRun {
    private static final ObjectMapper M = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private static JsonNode read(Path p) throws IOException {
        return M.readTree(Files.readAllBytes(p));
    }

    private static String shortHash(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            b.append(String.format("%02x", d[i]));
        }
        return b.toString();
    }

    @Test
    public void preview() throws Exception {
        String dirProp = System.getProperty("halo.preview.dir");
        Assume.assumeNotNull(dirProp);
        Path dir = Paths.get(dirProp);
        String periodId = System.getProperty("halo.preview.period", "2026-10");
        String through = System.getProperty("halo.preview.through");
        Period period = through == null ? Period.of(periodId) : Period.toDate(periodId, LocalDate.parse(through));
        Instant asOf = Instant.parse(System.getProperty("halo.preview.asof", period.endUtc().plusSeconds(2 * 3600) + ""));
        String mappingFrom = System.getProperty("halo.preview.mapping.from", period.firstDay().minusDays(30).toString());

        // domains: synthetic numeric ids and parent chains
        JsonNode doms = read(dir.resolve(periodId + "/domains.json"));
        Map<String, Long> domainIds = new HashMap<>();
        Map<String, String> parent = new HashMap<>();
        Map<String, String> domainName = new HashMap<>();
        for (JsonNode d : doms) {
            domainIds.put(d.get("id").asText(), (long) (domainIds.size() + 1));
            parent.put(d.get("id").asText(), d.path("parentdomainid").asText(null));
            domainName.put(d.get("id").asText(), d.get("name").asText());
        }
        Map<Long, List<Long>> chains = new HashMap<>();
        for (String u : domainIds.keySet()) {
            List<Long> chain = new ArrayList<>();
            for (String c = u; c != null && domainIds.containsKey(c); c = parent.get(c)) {
                chain.add(domainIds.get(c));
            }
            chains.put(domainIds.get(u), chain);
        }

        // virtual machines and guest OS
        JsonNode vms = read(dir.resolve(periodId + "/vms.json"));
        Map<String, String> osCategory = new HashMap<>();
        for (JsonNode o : read(dir.resolve(periodId + "/ostypes.json"))) {
            osCategory.put(o.get("id").asText(), (o.path("oscategoryname").asText("") + " " + o.path("description").asText("")).toLowerCase());
        }
        Map<String, Boolean> windows = new HashMap<>();
        Map<String, List<String>> vmByName = new HashMap<>();
        for (JsonNode v : vms) {
            String os = osCategory.get(v.path("guestosid").asText(""));
            windows.put(v.get("id").asText(), os == null ? null : os.contains("windows"));
            vmByName.computeIfAbsent(v.get("name").asText().toLowerCase(), k -> new ArrayList<>()).add(v.get("id").asText() + "|" + domainName.get(v.path("domainid").asText()));
        }

        // mapping rows (confirmed rows with a client only: the importer's candidates), dated as-if from mappingFrom
        List<MappingRow> rows = new ArrayList<>();
        int unresolved = 0;
        long id = 0;
        for (JsonNode r : read(dir.resolve("map.json"))) {
            if (!"confirmed".equals(r.path("status").asText()) || r.path("halo_client_id").isNull()) {
                continue;
            }
            MappingRow m = new MappingRow().setId(++id).setUuid("m" + id).setHaloClientId(r.get("halo_client_id").asLong()).setHaloClientName(r.path("halo_client_name").asText(null))
                    .setServiceClass(ServiceClass.fromDb(r.get("service_class").asText())).setBillable(r.get("billable").asBoolean())
                    .setValidFrom(LocalDate.parse(mappingFrom).atStartOfDay().toInstant(ZoneOffset.UTC));
            if ("domain".equals(r.get("scope").asText())) {
                Long did = domainIds.get(r.get("domain_uuid").asText());
                if (did == null) {
                    unresolved++;
                    continue;
                }
                m.setScope(Scope.DOMAIN).setDomainId(did).setDomainUuid(r.get("domain_uuid").asText());
            } else {
                String path = r.path("resource_domain_path").asText("");
                String dn = path.substring(path.lastIndexOf('/') + 1);
                List<String> hits = new ArrayList<>();
                for (String c : vmByName.getOrDefault(r.get("resource_name").asText().toLowerCase(), Collections.<String>emptyList())) {
                    if (c.endsWith("|" + dn)) {
                        hits.add(c.split("\\|")[0]);
                    }
                }
                if (hits.size() != 1) {
                    unresolved++;
                    continue;
                }
                m.setScope(Scope.RESOURCE).setResourceType("VirtualMachine").setResourceUuid(hits.get(0));
            }
            rows.add(m);
        }

        // fixed service offerings: the CPU and memory a usage record of such an offering may fall back to (dynamic offerings have none)
        Map<String, long[]> offeringCpuRam = new HashMap<>();
        Path so = dir.resolve(periodId + "/serviceofferings.json");
        if (Files.exists(so)) {
            for (JsonNode o : read(so)) {
                if (!o.path("iscustomized").asBoolean(false) && o.hasNonNull("cpunumber") && o.hasNonNull("memory")) {
                    offeringCpuRam.put(o.get("id").asText(), new long[] {o.get("cpunumber").asLong(), o.get("memory").asLong()});
                }
            }
        }

        // SKUs
        List<Sku> skus = new ArrayList<>();
        long sid = 0;
        for (JsonNode s : read(dir.resolve("sku.json"))) {
            skus.add(new Sku().setId(++sid).setUuid("s" + sid).setName(s.get("name").asText()).setHaloItemId(s.get("haloItemId").asLong())
                    .setModel(Sku.Model.valueOf(s.get("model").asText().toUpperCase())).setSource(Sku.Source.valueOf(s.get("source").asText()))
                    .setRounding(Sku.Rounding.valueOf(s.get("rounding").asText().toUpperCase())).setValidFrom(Instant.EPOCH));
        }

        // usage rows grouped by GMT day
        Map<LocalDate, List<UsageRow>> byDay = new HashMap<>();
        int usageRows = 0;
        for (String line : Files.readAllLines(dir.resolve(periodId + "/usage.jsonl"), StandardCharsets.UTF_8)) {
            JsonNode j = M.readTree(line);
            int type = j.get("usagetype").asInt();
            String domainUuid = j.get("domainid").asText();
            UsageRow u = new UsageRow().setUsageType(type).setStart(Instant.parse(j.get("startdate").asText().replace("+0000", "Z"))).setHours(Double.parseDouble(j.get("rawusage").asText()))
                    .setDomainId(domainIds.get(domainUuid)).setDomainUuid(domainUuid).setAccountId(1).setOfferingUuid(j.path("offeringid").asText(null));
            boolean vmType = type == UsageRow.RUNNING_VM || type == UsageRow.ALLOCATED_VM;
            if (j.has("cpunumber")) {
                u.setCpu(j.get("cpunumber").asLong());
            } else if (vmType && offeringCpuRam.containsKey(j.path("offeringid").asText())) {
                u.setCpu(offeringCpuRam.get(j.get("offeringid").asText())[0]);
            }
            if (j.has("memory")) {
                u.setMemoryMb(j.get("memory").asLong());
            } else if (vmType && offeringCpuRam.containsKey(j.path("offeringid").asText())) {
                u.setMemoryMb(offeringCpuRam.get(j.get("offeringid").asText())[1]);
            }
            if (j.has("size")) {
                u.setSizeBytes(j.get("size").asLong());
            }
            if (type == UsageRow.RUNNING_VM || type == UsageRow.ALLOCATED_VM) {
                u.setHypervisor(j.path("type").asText(null));
            }
            if (type == UsageRow.IP_ADDRESS) {
                u.setSystem(j.path("issystem").asBoolean()).setSourceNat(j.path("issourcenat").asBoolean());
            }
            String vm = j.path("virtualmachineid").asText(null);
            boolean systemVmId = vm != null && j.path("description").asText("").matches(".* usage for [vsr]-\\d+-VM \\(.*");
            if (systemVmId) {
                u.setVmIdUnreliable(true).setResourceType("VirtualMachine").setResourceUuid("vmname:" + j.path("name").asText()).setResourceName(j.path("name").asText(null))
                        .setWindows(j.path("osdisplayname").asText("").toLowerCase().contains("windows") || j.path("oscategoryname").asText("").toLowerCase().contains("windows"));
            } else if (vm != null) {
                u.setVmUuid(vm).setResourceType("VirtualMachine").setResourceUuid(vm).setResourceName(j.path("name").asText(null)).setWindows(windows.get(vm));
            } else {
                String kind = type == UsageRow.VOLUME ? "Volume" : type == UsageRow.IP_ADDRESS ? "PublicIpAddress" : type == UsageRow.VPC ? "Vpc" : "Usage" + type;
                u.setResourceType(kind).setResourceUuid(j.has("usageid") ? j.get("usageid").asText() : kind + ":" + domainUuid + ":" + j.path("offeringid").asText("") + ":" + j.path("size").asText(""));
            }
            byDay.computeIfAbsent(u.day(), k -> new ArrayList<>()).add(u);
            usageRows++;
        }

        // Halo recurring invoices
        Map<Long, List<RiSnapshot>> byClient = new HashMap<>();
        int invoices = 0;
        for (JsonNode n : read(dir.resolve("halo/recurring_invoices.json"))) {
            RiSnapshot r = RiSnapshot.parse(n);
            byClient.computeIfAbsent(r.getClientId(), k -> new ArrayList<>()).add(r);
            invoices++;
        }
        Map<Long, String> names = new HashMap<>();
        for (JsonNode c : read(dir.resolve("halo/clients.json"))) {
            names.put(c.get("id").asLong(), c.path("name").asText(null));
        }

        Attribution attribution = (r, day) -> MappingResolver.resolve(rows, new ResourceRef(r.getResourceType(), r.getResourceUuid(), r.getDomainId(), r.getAccountId()), chains.get(r.getDomainId()),
                day.atStartOfDay().toInstant(ZoneOffset.UTC)).map(Resolution::new);
        LinePlanner.Input in = new LinePlanner.Input().now(asOf).claims(new ArrayList<>()).invoicesByClient(byClient).clientNames(names);
        List<DetailRow> detail = new ArrayList<>();
        PreviewBuilder.Result res = PreviewBuilder.build(period, skus, d -> byDay.getOrDefault(d, Collections.<UsageRow>emptyList()), attribution, detail::addAll, in);

        Map<Long, Sku> skuById = new HashMap<>();
        for (Sku s : skus) {
            skuById.put(s.getId(), s);
        }
        write(dir, periodId, period, asOf, mappingFrom, usageRows, invoices, unresolved, rows, res, detail, names, skuById, domainName);
    }

    private static String qty(BigDecimal v) {
        return v == null ? "" : v.stripTrailingZeros().toPlainString();
    }

    private void write(Path dir, String periodId, Period period, Instant asOf, String mappingFrom, int usageRows, int invoices, int unresolved, List<MappingRow> mappings, PreviewBuilder.Result res,
            List<DetailRow> detail, Map<Long, String> names, Map<Long, Sku> skus, Map<String, String> domainName) throws Exception {
        File out = dir.resolve("out").toFile();
        out.mkdirs();
        Map<String, Object> full = new LinkedHashMap<>();
        full.put("period", periodId);
        full.put("servicePeriod", period.describe());
        full.put("asOf", asOf.toString());
        full.put("mappingTreatedAsValidFrom", mappingFrom);
        full.put("usageRows", usageRows);
        full.put("recurringInvoices", invoices);
        full.put("mappingRows", mappings.size());
        full.put("mappingRowsUnresolved", unresolved);
        full.put("totals", res.getTotals());
        List<Map<String, Object>> lines = new ArrayList<>();
        List<String> csv = new ArrayList<>();
        csv.add("client_id,sku,kind,ri_id,line_id,halo_qty,proposed_qty,difference,state,note");
        List<String> csvFull = new ArrayList<>();
        csvFull.add("client_id,client_name,sku,kind,ri_id,line_id,halo_qty,proposed_qty,difference,unit_price,est_value,state,note");
        for (PlannedLine l : res.getLines()) {
            Map<String, Object> m = new LinkedHashMap<>();
            String sku = skus.get(l.getSkuMapId()).getName();
            BigDecimal diff = l.getProposedQty() != null && l.getHaloQty() != null ? l.getProposedQty().subtract(l.getHaloQty()) : null;
            m.put("clientId", l.getHaloClientId());
            m.put("client", names.get(l.getHaloClientId()));
            m.put("sku", sku);
            m.put("kind", l.getKind().name().toLowerCase());
            m.put("recurringInvoice", l.getRecurringInvoiceId());
            m.put("line", l.getLineId());
            m.put("haloQty", qty(l.getHaloQty()));
            m.put("proposedQty", qty(l.getProposedQty()));
            m.put("difference", qty(diff));
            m.put("unitPrice", qty(l.getUnitPrice()));
            m.put("estimatedValue", qty(l.estimatedValue()));
            m.put("state", l.getState().db());
            m.put("note", l.getNote());
            lines.add(m);
            String note = l.getNote() == null ? "" : l.getNote().replace('"', '\'');
            csv.add(l.getHaloClientId() + "," + sku + "," + l.getKind().name().toLowerCase() + "," + l.getRecurringInvoiceId() + "," + l.getLineId() + "," + qty(l.getHaloQty()) + "," + qty(l.getProposedQty())
                    + "," + qty(diff) + "," + l.getState().db() + ",\"" + note + "\"");
            csvFull.add(l.getHaloClientId() + ",\"" + String.valueOf(names.get(l.getHaloClientId())).replace('"', '\'') + "\"," + sku + "," + l.getKind().name().toLowerCase() + "," + l.getRecurringInvoiceId() + ","
                    + l.getLineId() + "," + qty(l.getHaloQty()) + "," + qty(l.getProposedQty()) + "," + qty(diff) + "," + qty(l.getUnitPrice()) + "," + qty(l.estimatedValue()) + "," + l.getState().db() + ",\"" + note + "\"");
        }
        full.put("lines", lines);
        // per-client quantities: what a reviewer compares with hand-entered quantities
        List<Map<String, Object>> quantities = new ArrayList<>();
        for (ClientSkuQty q : res.getQuantities()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("clientId", q.getHaloClientId());
            m.put("sku", q.getSku().getName());
            m.put("lastDayQty", qty(q.getLastDayQty().setScale(4, java.math.RoundingMode.HALF_UP)));
            m.put("averageQty", qty(q.getAverageQty().setScale(4, java.math.RoundingMode.HALF_UP)));
            m.put("proposedQty", qty(q.getProposedQty()));
            quantities.add(m);
        }
        full.put("quantities", quantities);
        Map<String, Object> fullDomains = new LinkedHashMap<>();
        res.getAggregator().getUnmapped().forEach((k, b) -> fullDomains.put(domainName.getOrDefault(k, k), b.getUnitDays()));
        full.put("unmappedByDomainName", fullDomains);
        M.writeValue(new File(out, "preview-full-" + periodId + ".json"), full);
        Files.write(new File(out, "preview-full-" + periodId + ".csv").toPath(), csvFull, StandardCharsets.UTF_8);

        // redacted: client ids only, domains as short hashes, no prices, values, names or resource identifiers
        Map<String, Object> red = new LinkedHashMap<>(full);
        red.remove("unmappedByDomainName");
        Map<String, Object> totals = new LinkedHashMap<>(res.getTotals());
        totals.remove("estimatedValueChangeExTax");
        List<Map<String, Object>> un = new ArrayList<>();
        for (Map.Entry<String, org.apache.cloudstack.halopsa.billing.engine.Aggregator.UnmappedBucket> e : res.getAggregator().getUnmapped().entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("domain", "domain-" + shortHash(e.getKey()));
            m.put("resources", e.getValue().getResourceCount());
            Map<String, String> ud = new java.util.TreeMap<>();
            e.getValue().getUnitDays().forEach((k, v) -> ud.put(k, v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()));
            m.put("unitDays", ud);
            un.add(m);
        }
        totals.put("unmapped", un);
        List<Map<String, Object>> incRed = new ArrayList<>();
        for (Map.Entry<String, org.apache.cloudstack.halopsa.billing.engine.Aggregator.UnmappedBucket> e : res.getAggregator().getIncomplete().entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("domain", "domain-" + shortHash(e.getKey()));
            m.put("resources", e.getValue().getResourceCount());
            Map<String, String> rd = new java.util.TreeMap<>();
            e.getValue().getUnitDays().forEach((k, v) -> rd.put(k, v.toPlainString()));
            m.put("resourceDays", rd);
            incRed.add(m);
        }
        totals.put("incompleteUsage", incRed);
        red.put("totals", totals);
        List<Map<String, Object>> rl = new ArrayList<>();
        for (Map<String, Object> m : lines) {
            Map<String, Object> c = new LinkedHashMap<>(m);
            c.remove("client");
            c.remove("unitPrice");
            c.remove("estimatedValue");
            rl.add(c);
        }
        red.put("lines", rl);
        M.writeValue(new File(out, "preview-redacted-" + periodId + ".json"), red);
        Files.write(new File(out, "preview-redacted-" + periodId + ".csv").toPath(), csv, StandardCharsets.UTF_8);
        // the detail excluded rows summarised per reason, for the reviewer
        Map<String, Integer> ex = new java.util.TreeMap<>();
        Set<String> seen = new HashSet<>();
        for (DetailRow d : detail) {
            if (d.getExcludedReason() != null && seen.add(d.getExcludedReason() + "|" + d.getResourceUuid())) {
                ex.merge(d.getExcludedReason(), 1, Integer::sum);
            }
        }
        Files.write(new File(out, "excluded-resources-" + periodId + ".json").toPath(), M.writeValueAsBytes(ex));
        System.out.println("PREVIEW totals " + M.writeValueAsString(totals));
    }
}
