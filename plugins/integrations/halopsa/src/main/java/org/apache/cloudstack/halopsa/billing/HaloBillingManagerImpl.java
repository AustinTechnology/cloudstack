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

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.halopsa.billing.api.command.ApplyHaloBillingRunCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ApproveHaloBillingRunCmd;
import org.apache.cloudstack.halopsa.billing.api.command.CancelHaloBillingRunCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ClaimHaloBillingLinesCmd;
import org.apache.cloudstack.halopsa.billing.api.command.CreateHaloBillingRunCmd;
import org.apache.cloudstack.halopsa.billing.api.command.CreateHaloSkuMapCmd;
import org.apache.cloudstack.halopsa.billing.api.command.DeleteHaloSkuMapCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ListHaloBillingDetailCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ListHaloBillingLineClaimsCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ListHaloBillingLinesCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ListHaloBillingQuantitiesCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ListHaloBillingRunsCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ListHaloSkuMapsCmd;
import org.apache.cloudstack.halopsa.billing.api.command.ReleaseHaloBillingLineClaimCmd;
import org.apache.cloudstack.halopsa.billing.api.command.UpdateHaloSkuMapCmd;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingClaimResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingDetailResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingLineResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingQuantityResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloBillingRunResponse;
import org.apache.cloudstack.halopsa.billing.api.response.HaloSkuMapResponse;
import org.apache.cloudstack.halopsa.billing.engine.Period;
import org.apache.cloudstack.halopsa.billing.engine.RiSnapshot;
import org.apache.cloudstack.halopsa.billing.engine.Sku;
import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.core.schema.SchemaInstaller;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.CallClass;
import org.apache.cloudstack.halopsa.spi.CustomerMappingService;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.HaloAlerts;
import org.apache.cloudstack.halopsa.spi.HaloApiException;
import org.apache.cloudstack.halopsa.spi.HaloClient;
import org.apache.cloudstack.halopsa.spi.HaloMetrics;
import org.apache.cloudstack.halopsa.spi.HaloWriter;
import org.apache.cloudstack.halopsa.spi.HistoryService;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.SyncScheduler;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.exception.InvalidParameterValueException;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Billing lane (DESIGN section 7): SKU map, line claims and the run lifecycle generate, preview, approve, apply, correct. Usage and Halo are read
 * in the background; every Halo write goes through the core outbox and only for claimed lines.
 */
public class HaloBillingManagerImpl extends ManagerBase implements HaloBillingService, Configurable {
    private static final Logger LOG = LogManager.getLogger(HaloBillingManagerImpl.class);
    static final String STREAM = "billing.monthly";

    private static final String CATEGORY = "Advanced";
    public static final ConfigKey<String> BillingMode = new ConfigKey<>(CATEGORY, String.class, "halopsa.billing.mode", "off",
            "HaloPSA billing mode: off, dryrun (build previews, record writes, send nothing) or live. Runs at the lower of this and halopsa.write.mode.", true);
    public static final ConfigKey<Integer> RunDay = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.billing.run.day", "1",
            "Day of the month (AWST) on which the monthly billing run for the previous month is created", true);
    public static final ConfigKey<Integer> RunHour = new ConfigKey<>(CATEGORY, Integer.class, "halopsa.billing.run.hour", "10",
            "Hour of the day (AWST) from which the monthly billing run is created", true);
    public static final ConfigKey<Boolean> ApplyAdjustments = new ConfigKey<>(CATEGORY, Boolean.class, "halopsa.billing.apply.adjustments", "false",
            "Reserved: write pro-rata adjustments as once-off lines. Not implemented in v1: adjustments are shown and entered by hand", true);
    public static final ConfigKey<Boolean> LegacyRetired = new ConfigKey<>(CATEGORY, Boolean.class, "halopsa.billing.legacy.retired", "false",
            "Set to true only after billing-recon's CloudStack provider is retired and verified off (DESIGN 12.3 step 2). A live apply is refused while false", true);
    public static final ConfigKey<String> MeteredDescriptionField = new ConfigKey<>(CATEGORY, String.class, "halopsa.billing.metered.description.field", "",
            "Halo recurring-invoice line field that receives \"<item> <Mon YYYY> (avg GB)\" on metered lines (for example item_shortdescription). It also receives the description of PRICED (external meter) lines. Empty = quantity only. The field is not yet proven on production Halo", true);

    @Inject
    private HaloClient halo;
    @Inject
    private HaloWriter writer;
    @Inject
    private FeatureModes modes;
    @Inject
    private CustomerMappingService mappings;
    @Inject
    private HistoryService history;
    @Inject
    private HaloAlerts alerts;
    @Inject
    private HaloMetrics metrics;
    @Inject
    private SyncScheduler scheduler;
    @Inject
    private BillingMeterRegistry meterRegistry;

    private ExecutorService executor;
    private BillingRunner runner;
    private ApplyRunner applier;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        BillingStore.ensureColumns();
        return true;
    }

    @Override
    public boolean start() {
        executor = Executors.newSingleThreadExecutor(new NamedThreadFactory("HaloBilling"));
        runner = new BillingRunner(halo, new MappingAttribution(mappings), history, alerts, metrics, meterRegistry, new MappingDomainAttribution(mappings));
        applier = new ApplyRunner(halo, writer, history, metrics, meterRegistry);
        scheduler.register(STREAM, () -> Duration.ofHours(1), ctx -> monthlyTick(ctx));
        return true;
    }

    @Override
    public boolean stop() {
        if (executor != null) {
            executor.shutdownNow();
        }
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private static Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(callerUserId(), CallContext.current().getCallingAccount().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private static Date date(Instant i) {
        return i == null ? null : Date.from(i);
    }

    static Instant parseInstant(String s, String what) {
        if (StringUtils.isBlank(s)) {
            return null;
        }
        String v = s.trim();
        try {
            return v.length() <= 10 ? LocalDate.parse(v).atStartOfDay().toInstant(ZoneOffset.UTC) : Instant.parse(v);
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidParameterValueException(what + " must be yyyy-MM-dd (00:00 GMT) or an ISO instant, got '" + s + "'");
        }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> c, String s, String what) {
        try {
            return Enum.valueOf(c, s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterValueException(what + " is not valid: " + s);
        }
    }

    private static BigDecimal decimal(String s, String what) {
        if (StringUtils.isBlank(s)) {
            return null;
        }
        try {
            return new BigDecimal(s.trim());
        } catch (NumberFormatException e) {
            throw new InvalidParameterValueException(what + " must be a number");
        }
    }

    private Mode billingMode() {
        return modes.modeFor(Feature.BILLING);
    }

    private static String plain(Object o) {
        return o == null ? null : o instanceof BigDecimal ? ((BigDecimal) o).stripTrailingZeros().toPlainString() : o.toString();
    }

    private Row skuRow(String uuid) {
        Row r = HaloDb.queryOne("SELECT * FROM cloud.halo_sku_map WHERE uuid = ? AND removed IS NULL", uuid);
        if (r == null) {
            throw new InvalidParameterValueException("Unknown SKU map entry " + uuid);
        }
        return r;
    }

    // ------------------------------------------------------------------ SKU map

    private HaloSkuMapResponse toResponse(Row r) {
        HaloSkuMapResponse s = new HaloSkuMapResponse();
        s.setId(r.str("uuid"));
        s.setName(r.str("name"));
        s.setHaloItemId(r.lng("halo_item_id"));
        s.setModel(r.str("model"));
        s.setSource(r.str("source"));
        s.setFilter(r.str("filter_json"));
        s.setBasis(r.str("basis"));
        s.setMinPerVm(plain(r.get("min_per_vm")));
        s.setRounding(r.str("rounding"));
        s.setEnabled(r.bool("enabled"));
        s.setValidFrom(date(r.instant("valid_from")));
        s.setValidTo(date(r.instant("valid_to")));
        return s;
    }

    @Override
    public List<HaloSkuMapResponse> listSkuMaps(String id) {
        List<HaloSkuMapResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query("SELECT * FROM cloud.halo_sku_map WHERE removed IS NULL" + (id == null ? "" : " AND uuid = ?") + " ORDER BY id", id == null ? new Object[0] : new Object[] {id})) {
            out.add(toResponse(r));
        }
        return out;
    }

    @Override
    public HaloSkuMapResponse createSkuMap(String name, Long haloItemId, String model, String source, String filter, String basis, String minPerVm, String rounding, Boolean enabled,
            String validFrom, String validTo) {
        Sku.Model m = parseEnum(Sku.Model.class, model, "model");
        Sku.Source src = parseEnum(Sku.Source.class, source, "source");
        Sku.Basis b = basis == null ? Sku.Basis.ALLOCATED : parseEnum(Sku.Basis.class, basis, "basis");
        Sku.Rounding rd = rounding == null ? (m == Sku.Model.METERED ? Sku.Rounding.ROUND2 : Sku.Rounding.CEIL) : parseEnum(Sku.Rounding.class, rounding, "rounding");
        String f = normalise(filter);
        checkExternalPairing(m, src, f);
        Instant from = validFrom == null ? Instant.now() : parseInstant(validFrom, "validfrom");
        Instant to = parseInstant(validTo, "validto");
        if (to != null && !to.isAfter(from)) {
            throw new InvalidParameterValueException("validto must be after validfrom");
        }
        if (haloItemId == null || haloItemId <= 0) {
            throw new InvalidParameterValueException("haloitemid must be a Halo catalogue item id");
        }
        String uuid = UUID.randomUUID().toString();
        HaloDb.insert("INSERT INTO cloud.halo_sku_map (uuid, name, halo_item_id, model, source, filter_json, basis, min_per_vm, rounding, enabled, valid_from, valid_to, created) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                uuid, name, haloItemId, m.name().toLowerCase(), src.name(), f, b.name().toLowerCase(), decimal(minPerVm, "minpervm"), rd.name().toLowerCase(), enabled == null || enabled, from, to, Instant.now());
        event(EVENT_SKU_CREATE, "Mapped " + src + " to Halo item " + haloItemId + " (" + name + ")");
        history.record("SkuMap", uuid, Feature.BILLING, "Billing", "SKU map created: " + name + " -> item " + haloItemId, callerUserId(), null);
        return toResponse(skuRow(uuid));
    }

    /**
     * PRICED needs EXTERNAL (the source supplies quantity and unit price); EXTERNAL takes PRICED or SUBSCRIPTION (a quantity-only meter: Halo keeps the price).
     * The SKU must name its meter: a typo would otherwise bill nothing and show nothing.
     */
    static void checkExternalPairing(Sku.Model m, Sku.Source src, String normalisedFilter) {
        if (m == Sku.Model.PRICED && src != Sku.Source.EXTERNAL) {
            throw new InvalidParameterValueException("model priced and source EXTERNAL go together: an external meter supplies quantity and unit price, usage-based sources do not");
        }
        if (src == Sku.Source.EXTERNAL && m != Sku.Model.PRICED && m != Sku.Model.SUBSCRIPTION) {
            throw new InvalidParameterValueException("an EXTERNAL SKU is model priced (quantity and unit price from the source) or subscription (quantity only from the source)");
        }
        if (src == Sku.Source.EXTERNAL) {
            Sku probe = new Sku();
            BillingStore.applyFilter(probe, normalisedFilter);
            if (probe.getMeterKey() == null) {
                throw new InvalidParameterValueException("an EXTERNAL SKU names its meter in the filter, for example {\"meter\":\"voice.calls\"}");
            }
        }
    }

    private static String normalise(String filter) {
        try {
            return BillingStore.normaliseFilter(filter);
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterValueException(e.getMessage());
        }
    }

    private long openClaimCount(long skuId) {
        return HaloDb.queryOne("SELECT COUNT(*) AS n FROM cloud.halo_billing_line_claim WHERE sku_map_id = ? AND released IS NULL", skuId).lng("n", 0);
    }

    @Override
    public HaloSkuMapResponse updateSkuMap(String id, String name, Long haloItemId, String filter, String basis, String minPerVm, String rounding, Boolean enabled, String validTo) {
        Row cur = skuRow(id);
        long skuId = cur.lng("id", 0);
        if (haloItemId != null && haloItemId != cur.lng("halo_item_id", 0) && openClaimCount(skuId) > 0) {
            throw new InvalidParameterValueException("The Halo item cannot change while the SKU has open line claims: release them first");
        }
        if (filter != null && "EXTERNAL".equals(cur.str("source"))) {
            checkExternalPairing(parseEnum(Sku.Model.class, cur.str("model"), "model"), Sku.Source.EXTERNAL, normalise(filter));
        }
        Instant to = validTo == null ? cur.instant("valid_to") : parseInstant(validTo, "validto");
        if (to != null && !to.isAfter(cur.instant("valid_from"))) {
            throw new InvalidParameterValueException("validto must be after validfrom");
        }
        HaloDb.update("UPDATE cloud.halo_sku_map SET name = ?, halo_item_id = ?, filter_json = ?, basis = ?, min_per_vm = ?, rounding = ?, enabled = ?, valid_to = ? WHERE id = ?",
                name == null ? cur.str("name") : name, haloItemId == null ? cur.lng("halo_item_id") : haloItemId, filter == null ? cur.str("filter_json") : normalise(filter),
                basis == null ? cur.str("basis") : parseEnum(Sku.Basis.class, basis, "basis").name().toLowerCase(), minPerVm == null ? cur.get("min_per_vm") : decimal(minPerVm, "minpervm"),
                rounding == null ? cur.str("rounding") : parseEnum(Sku.Rounding.class, rounding, "rounding").name().toLowerCase(), enabled == null ? cur.bool("enabled") : enabled, to, skuId);
        event(EVENT_SKU_UPDATE, "Updated SKU map " + cur.str("name"));
        history.record("SkuMap", id, Feature.BILLING, "Billing", "SKU map updated", callerUserId(), null);
        return toResponse(skuRow(id));
    }

    @Override
    public HaloSkuMapResponse deleteSkuMap(String id) {
        Row cur = skuRow(id);
        if (openClaimCount(cur.lng("id", 0)) > 0) {
            throw new InvalidParameterValueException("The SKU has open line claims: release them first");
        }
        HaloSkuMapResponse r = toResponse(cur);
        HaloDb.update("UPDATE cloud.halo_sku_map SET removed = ?, enabled = 0 WHERE id = ?", Instant.now(), cur.lng("id", 0));
        event(EVENT_SKU_DELETE, "Removed SKU map " + cur.str("name"));
        history.record("SkuMap", id, Feature.BILLING, "Billing", "SKU map removed", callerUserId(), null);
        return r;
    }

    // ------------------------------------------------------------------ claims

    private Map<Long, String> skuNames() {
        Map<Long, String> m = new HashMap<>();
        for (Row r : HaloDb.query("SELECT id, name FROM cloud.halo_sku_map")) {
            m.put(r.lng("id"), r.str("name"));
        }
        return m;
    }

    private Map<Long, String> clientNames() {
        Map<Long, String> m = new HashMap<>();
        for (Row r : HaloDb.query("SELECT halo_client_id, name FROM cloud.halo_client_cache")) {
            m.put(r.lng("halo_client_id"), r.str("name"));
        }
        return m;
    }

    private HaloBillingClaimResponse toClaim(Row r, Map<Long, String> skus, Map<Long, String> clients, Map<Long, String> skuUuids) {
        HaloBillingClaimResponse c = new HaloBillingClaimResponse();
        c.setId(r.str("uuid"));
        c.setHaloClientId(r.lng("halo_client_id"));
        c.setHaloClientName(clients.get(r.lng("halo_client_id")));
        c.setHaloRecurringInvoiceId(r.lng("halo_recurring_invoice_id"));
        c.setHaloLineId(r.lng("halo_line_id"));
        c.setHaloItemId(r.lng("halo_item_id"));
        c.setSkuMapId(skuUuids.get(r.lng("sku_map_id")));
        c.setSkuName(skus.get(r.lng("sku_map_id")));
        c.setClaimed(date(r.instant("claimed")));
        c.setReleased(date(r.instant("released")));
        return c;
    }

    private Map<Long, String> skuUuids() {
        Map<Long, String> m = new HashMap<>();
        for (Row r : HaloDb.query("SELECT id, uuid FROM cloud.halo_sku_map")) {
            m.put(r.lng("id"), r.str("uuid"));
        }
        return m;
    }

    @Override
    public List<HaloBillingClaimResponse> listClaims(Long haloClientId, Boolean includeReleased) {
        StringBuilder sql = new StringBuilder("SELECT * FROM cloud.halo_billing_line_claim WHERE 1 = 1");
        List<Object> a = new ArrayList<>();
        if (haloClientId != null) {
            sql.append(" AND halo_client_id = ?");
            a.add(haloClientId);
        }
        if (includeReleased == null || !includeReleased) {
            sql.append(" AND released IS NULL");
        }
        sql.append(" ORDER BY halo_client_id, id");
        Map<Long, String> skus = skuNames();
        Map<Long, String> clients = clientNames();
        Map<Long, String> uuids = skuUuids();
        List<HaloBillingClaimResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), a.toArray())) {
            out.add(toClaim(r, skus, clients, uuids));
        }
        return out;
    }

    @Override
    public HaloBillingClaimResponse claim(Long haloClientId, String skuMapId, Long recurringInvoiceId, Long lineId) {
        Row sku = skuRow(skuMapId);
        if (!halo.isConfigured()) {
            throw new CloudRuntimeException("No enabled HaloPSA provider: cannot read the line to claim");
        }
        JsonNode n;
        try {
            Map<String, String> p = new HashMap<>();
            p.put("includedetails", "true");
            p.put("includelines", "true");
            n = halo.getById("RecurringInvoice", recurringInvoiceId, p, CallClass.INTERACTIVE);
        } catch (HaloApiException e) {
            throw new CloudRuntimeException("Could not read the recurring invoice from Halo: " + e.getMessage());
        }
        if (n == null) {
            throw new InvalidParameterValueException("Halo has no recurring invoice " + recurringInvoiceId);
        }
        RiSnapshot ri = RiSnapshot.parse(n);
        if (ri.getClientId() != haloClientId) {
            throw new InvalidParameterValueException("Recurring invoice " + recurringInvoiceId + " belongs to Halo client " + ri.getClientId() + ", not " + haloClientId);
        }
        RiSnapshot.Line line = ri.line(lineId);
        if (line == null) {
            throw new InvalidParameterValueException("Recurring invoice " + recurringInvoiceId + " has no line " + lineId);
        }
        if (line.getItemId() != sku.lng("halo_item_id", 0)) {
            throw new InvalidParameterValueException("Line " + lineId + " bills Halo item " + line.getItemId() + ", but the SKU maps item " + sku.lng("halo_item_id", 0));
        }
        String uuid = UUID.randomUUID().toString();
        try {
            HaloDb.insert("INSERT INTO cloud.halo_billing_line_claim (uuid, halo_client_id, halo_recurring_invoice_id, halo_line_id, halo_item_id, sku_map_id, claimed_by, claimed, open_line_key, open_client_sku) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?)", uuid, haloClientId, recurringInvoiceId, lineId, line.getItemId(), sku.lng("id", 0), callerUserId(), Instant.now(), lineId, haloClientId + ":" + sku.lng("id", 0));
        } catch (CloudRuntimeException e) {
            throw new InvalidParameterValueException("The line is already claimed, or the client already has an open claim for this SKU: release it first");
        }
        event(EVENT_CLAIM, "Claimed line " + lineId + " of recurring invoice " + recurringInvoiceId + " for Halo client " + haloClientId);
        history.record("BillingClaim", uuid, Feature.BILLING, "Billing", "Claimed Halo line " + lineId + " (" + line.getItemName() + ") for client " + haloClientId, callerUserId(), null);
        return toClaim(HaloDb.queryOne("SELECT * FROM cloud.halo_billing_line_claim WHERE uuid = ?", uuid), skuNames(), clientNames(), skuUuids());
    }

    @Override
    public HaloBillingClaimResponse releaseClaim(String id) {
        Row c = HaloDb.queryOne("SELECT * FROM cloud.halo_billing_line_claim WHERE uuid = ?", id);
        if (c == null || c.instant("released") != null) {
            throw new InvalidParameterValueException("No open claim " + id);
        }
        HaloDb.update("UPDATE cloud.halo_billing_line_claim SET released = ?, released_by = ?, open_line_key = NULL, open_client_sku = NULL WHERE id = ?", Instant.now(), callerUserId(), c.lng("id", 0));
        event(EVENT_RELEASE, "Released the claim on line " + c.lng("halo_line_id", 0));
        history.record("BillingClaim", id, Feature.BILLING, "Billing", "Claim released", callerUserId(), null);
        return toClaim(HaloDb.queryOne("SELECT * FROM cloud.halo_billing_line_claim WHERE uuid = ?", id), skuNames(), clientNames(), skuUuids());
    }

    // ------------------------------------------------------------------ run views

    private HaloBillingRunResponse runResponse(Row r) {
        HaloBillingRunResponse o = new HaloBillingRunResponse();
        Period p = Period.of(r.str("period"));
        o.setId(r.str("uuid"));
        o.setKind(r.str("kind"));
        o.setPeriod(r.str("period"));
        o.setServicePeriod(p.describe());
        o.setMode(r.str("mode"));
        o.setUsageCompleteThrough(date(r.instant("usage_complete_through")));
        o.setState(r.str("state"));
        if (r.lng("supersedes_run_id") != null) {
            Row s = BillingStore.run(r.lng("supersedes_run_id"));
            o.setSupersedesRunId(s == null ? null : s.str("uuid"));
        }
        o.setCreated(date(r.instant("created")));
        o.setApproved(date(r.instant("approved")));
        o.setApprovedBy(r.lng("approved_by"));
        o.setApplied(date(r.instant("applied")));
        o.setTotals(r.str("totals_json"));
        o.setError(r.str("error"));
        return o;
    }

    private Row runRow(String uuid) {
        Row r = BillingStore.runByUuid(uuid);
        if (r == null) {
            throw new InvalidParameterValueException("Unknown billing run " + uuid);
        }
        return r;
    }

    @Override
    public List<HaloBillingRunResponse> listRuns(String id, String period, String state) {
        StringBuilder sql = new StringBuilder("SELECT * FROM cloud.halo_billing_run WHERE 1 = 1");
        List<Object> a = new ArrayList<>();
        if (id != null) {
            sql.append(" AND uuid = ?");
            a.add(id);
        }
        if (period != null) {
            sql.append(" AND `period` = ?");
            a.add(period);
        }
        if (state != null) {
            sql.append(" AND state = ?");
            a.add(state);
        }
        sql.append(" ORDER BY id DESC");
        List<HaloBillingRunResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), a.toArray())) {
            out.add(runResponse(r));
        }
        return out;
    }

    @Override
    public List<HaloBillingLineResponse> listLines(String runId, Long haloClientId, String state, String lineKind) {
        Row run = runRow(runId);
        StringBuilder sql = new StringBuilder("SELECT l.*, c.uuid AS claim_uuid FROM cloud.halo_billing_line l LEFT JOIN cloud.halo_billing_line_claim c ON l.claim_id = c.id WHERE l.run_id = ?");
        List<Object> a = new ArrayList<>();
        a.add(run.lng("id"));
        if (haloClientId != null) {
            sql.append(" AND l.halo_client_id = ?");
            a.add(haloClientId);
        }
        if (state != null) {
            sql.append(" AND l.state = ?");
            a.add(state);
        }
        if (lineKind != null) {
            sql.append(" AND l.line_kind = ?");
            a.add(lineKind);
        }
        sql.append(" ORDER BY l.halo_client_name, l.halo_client_id, l.sku_map_id, l.id");
        Map<Long, String> skus = skuNames();
        List<HaloBillingLineResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), a.toArray())) {
            HaloBillingLineResponse l = new HaloBillingLineResponse();
            l.setId(r.str("uuid"));
            l.setRunId(runId);
            l.setHaloClientId(r.lng("halo_client_id"));
            l.setHaloClientName(r.str("halo_client_name"));
            l.setClaimId(r.str("claim_uuid"));
            l.setHaloRecurringInvoiceId(r.lng("halo_recurring_invoice_id"));
            l.setHaloLineId(r.lng("halo_line_id"));
            l.setHaloItemId(r.lng("halo_item_id"));
            l.setSkuName(skus.get(r.lng("sku_map_id")));
            l.setLineKind(r.str("line_kind"));
            BigDecimal proposed = (BigDecimal) r.get("proposed_qty");
            BigDecimal halo = (BigDecimal) r.get("halo_qty_at_preview");
            BigDecimal price = (BigDecimal) r.get("unit_price_seen");
            l.setRawQty(plain(r.get("raw_qty")));
            l.setHaloQty(plain(halo));
            l.setLastWrittenQty(plain(r.get("last_written_qty")));
            l.setProposedQty(plain(proposed));
            if (proposed != null && halo != null && ("quantity".equals(r.str("line_kind")) || "metered".equals(r.str("line_kind")) || "priced".equals(r.str("line_kind")))) {
                l.setDifference(plain(proposed.subtract(halo)));
            }
            l.setUnitPrice(plain(price));
            if ("priced".equals(r.str("line_kind"))) {
                BigDecimal proposedPrice = (BigDecimal) r.get("proposed_price");
                l.setProposedUnitPrice(plain(proposedPrice));
                l.setDescription(r.str("proposed_description"));
                l.setSource(r.str("source_key"));
                if (proposed != null && proposedPrice != null) {
                    l.setEstimatedValue(proposed.multiply(proposedPrice).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
                }
            } else if (proposed != null && price != null && !"adjustment".equals(r.str("line_kind")) && !"correction".equals(r.str("line_kind"))) {
                l.setEstimatedValue(proposed.multiply(price).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            }
            l.setNextCreation(date(r.instant("ri_next_creation")));
            l.setState(r.str("state"));
            l.setOutboxId(r.lng("outbox_id"));
            l.setNote(r.str("note"));
            out.add(l);
        }
        return out;
    }

    @Override
    public List<HaloBillingDetailResponse> listDetail(String runId, Long haloClientId, String excludedReason, String usageDay) {
        Row run = runRow(runId);
        StringBuilder sql = new StringBuilder("SELECT * FROM cloud.halo_billing_detail WHERE run_id = ?");
        List<Object> a = new ArrayList<>();
        a.add(run.lng("id"));
        if (haloClientId != null) {
            sql.append(" AND halo_client_id = ?");
            a.add(haloClientId);
        }
        if (excludedReason != null) {
            if ("any".equalsIgnoreCase(excludedReason)) {
                sql.append(" AND excluded_reason IS NOT NULL");
            } else {
                sql.append(" AND excluded_reason = ?");
                a.add(excludedReason);
            }
        }
        if (usageDay != null) {
            sql.append(" AND usage_day = ?");
            a.add(usageDay);
        }
        sql.append(" ORDER BY usage_day, halo_client_id, resource_uuid, sku_map_id LIMIT 20000");
        Map<Long, String> skus = skuNames();
        List<HaloBillingDetailResponse> out = new ArrayList<>();
        for (Row r : HaloDb.query(sql.toString(), a.toArray())) {
            HaloBillingDetailResponse d = new HaloBillingDetailResponse();
            d.setUsageDay(String.valueOf(r.get("usage_day")));
            d.setMappingId(r.lng("mapping_id"));
            d.setHaloClientId(r.lng("halo_client_id"));
            d.setResourceType(r.str("resource_type"));
            d.setResourceId(r.str("resource_uuid"));
            d.setResourceName(r.str("resource_name"));
            d.setDomainId(r.str("domain_uuid"));
            d.setSkuName(skus.get(r.lng("sku_map_id")));
            d.setQuantity(plain(r.get("quantity")));
            d.setExcludedReason(r.str("excluded_reason"));
            out.add(d);
        }
        return out;
    }

    @Override
    public List<HaloBillingQuantityResponse> listQuantities(Long haloClientId, String period) {
        Row run = HaloDb.queryOne("SELECT * FROM cloud.halo_billing_run WHERE kind = 'monthly' AND state IN ('preview','approved','applying','applied','partially_applied')"
                + (period == null ? "" : " AND `period` = ?") + " ORDER BY `period` DESC, id DESC LIMIT 1", period == null ? new Object[0] : new Object[] {period});
        List<HaloBillingQuantityResponse> out = new ArrayList<>();
        if (run == null) {
            return out;
        }
        Map<Long, String> skus = skuNames();
        StringBuilder sql = new StringBuilder("SELECT l.halo_client_id, MAX(l.halo_client_name) AS cn, l.sku_map_id, l.halo_item_id, l.line_kind, MAX(l.proposed_qty) AS q FROM cloud.halo_billing_line l "
                + "WHERE l.run_id = ? AND l.line_kind IN ('quantity','metered','priced')");
        List<Object> a = new ArrayList<>();
        a.add(run.lng("id"));
        if (haloClientId != null) {
            sql.append(" AND l.halo_client_id = ?");
            a.add(haloClientId);
        }
        sql.append(" GROUP BY l.halo_client_id, l.sku_map_id, l.halo_item_id, l.line_kind ORDER BY cn, l.sku_map_id");
        for (Row r : HaloDb.query(sql.toString(), a.toArray())) {
            HaloBillingQuantityResponse q = new HaloBillingQuantityResponse();
            q.setHaloClientId(r.lng("halo_client_id"));
            q.setHaloClientName(r.str("cn"));
            q.setSkuName(skus.get(r.lng("sku_map_id")));
            q.setHaloItemId(r.lng("halo_item_id"));
            q.setModel("metered".equals(r.str("line_kind")) ? "metered" : "priced".equals(r.str("line_kind")) ? "priced" : "subscription");
            q.setQuantity(plain(r.get("q")));
            q.setRunId(run.str("uuid"));
            q.setPeriod(run.str("period"));
            out.add(q);
        }
        return out;
    }

    // ------------------------------------------------------------------ run lifecycle

    @Override
    public HaloBillingRunResponse createRun(String periodText, String kind) {
        Mode mode = billingMode();
        if (mode == Mode.OFF) {
            throw new InvalidParameterValueException("HaloPSA billing is off (halopsa.billing.mode): turn it to dryrun to build previews");
        }
        long id = startRun(periodText, kind, callerUserId());
        Row run = BillingStore.run(id);
        event(EVENT_RUN_CREATE, "Started the " + run.str("kind") + " billing run for " + run.str("period"));
        return runResponse(run);
    }

    /** Validates, stores the run in {@code collecting} and queues the preview build. Used by the API and the monthly tick. */
    long startRun(String periodText, String kind, Long userId) {
        Period period;
        try {
            period = Period.of(periodText);
        } catch (IllegalArgumentException e) {
            throw new InvalidParameterValueException(e.getMessage());
        }
        boolean correction = "correction".equalsIgnoreCase(kind);
        if (kind != null && !correction && !"monthly".equalsIgnoreCase(kind)) {
            throw new InvalidParameterValueException("kind must be monthly or correction");
        }
        Instant now = Instant.now();
        if (now.isBefore(period.endUtc())) {
            throw new InvalidParameterValueException("Period " + period.id() + " is not closed yet: its last GMT usage day ends at " + period.endUtc());
        }
        if (!halo.isConfigured()) {
            throw new CloudRuntimeException("No enabled HaloPSA provider: the preview compares with Halo's current lines");
        }
        Instant lastJob = UsageReader.lastSuccessfulJob();
        if (lastJob == null || lastJob.isBefore(period.endUtc().minusSeconds(2))) {
            throw new CloudRuntimeException("Usage is not complete for " + period.id() + ": the usage server's last successful job ended " + lastJob + ", the period ends " + period.endUtc()
                    + ". A run never bills partial days");
        }
        if (BillingStore.skus(true).isEmpty()) {
            throw new InvalidParameterValueException("There is no enabled SKU map entry: create one first");
        }
        Row busy = HaloDb.queryOne("SELECT uuid FROM cloud.halo_billing_run WHERE `period` = ? AND state IN ('collecting','applying') LIMIT 1", period.id());
        if (busy != null) {
            throw new InvalidParameterValueException("Run " + busy.str("uuid") + " for " + period.id() + " is still " + "being built or applied");
        }
        // a partly applied run whose only open lines are blocked external lines may be run again: the source was not ready, and a later run picks it up (DESIGN 6.7)
        Row applied = HaloDb.queryOne("SELECT r.id, r.uuid FROM cloud.halo_billing_run r WHERE r.`period` = ? AND r.kind = 'monthly' AND (r.state = 'applied' OR (r.state = 'partially_applied' "
                + "AND (NOT EXISTS (SELECT 1 FROM cloud.halo_billing_line x WHERE x.run_id = r.id AND x.state = 'blocked') "
                + "OR EXISTS (SELECT 1 FROM cloud.halo_billing_line b WHERE b.run_id = r.id AND b.line_kind IN ('quantity','metered','priced') "
                + "AND b.state IN ('planned','conflict','late','rejected','unknown','dry_run'))))) ORDER BY r.id DESC LIMIT 1", period.id());
        Long base = null;
        if (correction) {
            if (applied == null) {
                throw new InvalidParameterValueException("There is no applied monthly run for " + period.id() + " to correct: create a monthly run instead");
            }
            base = applied.lng("id");
        } else if (applied != null) {
            throw new InvalidParameterValueException("Period " + period.id() + " already has an applied run (" + applied.str("uuid") + "): create a correction run");
        }
        HaloDb.update("UPDATE cloud.halo_billing_run SET state = 'superseded' WHERE `period` = ? AND kind = ? AND state IN ('preview','approved','failed')", period.id(), correction ? "correction" : "monthly");
        long id = BillingStore.insertRun(correction ? "correction" : "monthly", period.id(), period.startUtc(), period.endUtc(), billingMode().name().toLowerCase(), lastJob, base, userId);
        alerts.raiseOnTransition("halopsa.billing.awaiting.approval", HaloAlerts.State.OK, "HaloPSA billing run replaced", "A new run replaced the one awaiting approval");
        history.record("BillingRun", BillingStore.run(id).str("uuid"), Feature.BILLING, "Billing", "Run started for " + period.id() + " (" + (correction ? "correction" : "monthly") + ")", userId, null);
        final Long baseRun = base;
        final boolean corr = correction;
        executor.submit(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                runner.collect(id, period, corr, baseRun, userId, now);
            }
        });
        return id;
    }

    @Override
    public HaloBillingRunResponse approveRun(String id) {
        if (billingMode() == Mode.OFF) {
            throw new InvalidParameterValueException("HaloPSA billing is off");
        }
        Row run = runRow(id);
        int n = HaloDb.update("UPDATE cloud.halo_billing_run SET state = 'approved', approved_by = ?, approved = ? WHERE id = ? AND state = 'preview'", callerUserId(), Instant.now(), run.lng("id", 0));
        if (n != 1) {
            throw new InvalidParameterValueException("Only a run in preview can be approved; this one is " + run.str("state"));
        }
        alerts.raiseOnTransition("halopsa.billing.awaiting.approval", HaloAlerts.State.OK, "HaloPSA billing run approved", "Billing run " + id + " was approved");
        event(EVENT_RUN_APPROVE, "Approved billing run " + id + " for " + run.str("period"));
        history.record("BillingRun", id, Feature.BILLING, "Billing", "Approved by user " + callerUserId(), callerUserId(), null);
        return runResponse(BillingStore.run(run.lng("id", 0)));
    }

    @Override
    public HaloBillingRunResponse applyRun(String id) {
        Mode mode = billingMode();
        if (mode == Mode.OFF) {
            throw new InvalidParameterValueException("HaloPSA billing is off");
        }
        if (mode == Mode.LIVE && !Boolean.TRUE.equals(LegacyRetired.value())) {
            throw new InvalidParameterValueException("A live apply is refused while halopsa.billing.legacy.retired is false: billing-recon's CloudStack provider must be retired first (DESIGN 12.3)");
        }
        Row run = runRow(id);
        if ("correction".equals(run.str("kind"))) {
            throw new InvalidParameterValueException("Correction lines are entered in Halo by hand and are never written (DESIGN 7.6)");
        }
        long runId = run.lng("id", 0);
        int n = HaloDb.update("UPDATE cloud.halo_billing_run SET state = 'applying' WHERE id = ? AND state IN ('approved','partially_applied')", runId);
        if (n != 1) {
            throw new InvalidParameterValueException("Only an approved run can be applied; this one is " + run.str("state"));
        }
        event(EVENT_RUN_APPLY, "Applying billing run " + id + " for " + run.str("period") + " (" + mode.name().toLowerCase() + ")");
        history.record("BillingRun", id, Feature.BILLING, "Billing", "Apply started in " + mode.name().toLowerCase() + " mode", callerUserId(), null);
        final Long user = callerUserId();
        final String field = StringUtils.trimToNull(MeteredDescriptionField.value());
        executor.submit(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    applier.apply(runId, mode, user, field);
                } catch (RuntimeException e) {
                    LOG.warn("Apply of run {} failed: {}", id, e.getMessage(), e);
                    BillingStore.setRunState(runId, "partially_applied", "Apply failed: " + e.getMessage());
                }
            }
        });
        return runResponse(BillingStore.run(runId));
    }

    @Override
    public HaloBillingRunResponse cancelRun(String id) {
        Row run = runRow(id);
        int n = HaloDb.update("UPDATE cloud.halo_billing_run SET state = 'cancelled' WHERE id = ? AND state IN ('preview','approved','failed')", run.lng("id", 0));
        if (n != 1) {
            throw new InvalidParameterValueException("A run in state " + run.str("state") + " cannot be cancelled");
        }
        alerts.raiseOnTransition("halopsa.billing.awaiting.approval", HaloAlerts.State.OK, "HaloPSA billing run cancelled", "Billing run " + id + " was cancelled");
        event(EVENT_RUN_CANCEL, "Cancelled billing run " + id);
        history.record("BillingRun", id, Feature.BILLING, "Billing", "Cancelled", callerUserId(), null);
        return runResponse(BillingStore.run(run.lng("id", 0)));
    }

    // ------------------------------------------------------------------ monthly schedule

    /** Hourly: from the run day and hour (AWST) create the previous month's run once, waiting for the usage server (DESIGN 7.5 step 1). */
    void monthlyTick(org.apache.cloudstack.halopsa.spi.SyncContext ctx) {
        reapStuckRuns();
        if (billingMode() == Mode.OFF || !halo.isConfigured()) {
            return;
        }
        Instant now = Instant.now();
        ZonedDateTime awst = now.atZone(Period.AWST);
        int day = RunDay.value() == null ? 1 : RunDay.value();
        int hour = RunHour.value() == null ? 10 : RunHour.value();
        ZonedDateTime due = awst.withDayOfMonth(Math.min(day, awst.toLocalDate().lengthOfMonth())).withHour(hour).withMinute(0).withSecond(0).withNano(0);
        if (awst.isBefore(due)) {
            return;
        }
        Period p = Period.previousMonth(now);
        if (HaloDb.queryOne("SELECT 1 AS x FROM cloud.halo_billing_run WHERE `period` = ? AND kind = 'monthly' AND state NOT IN ('cancelled','failed') LIMIT 1", p.id()) != null) {
            alerts.raiseOnTransition("halopsa.billing.usage.incomplete", HaloAlerts.State.OK, "HaloPSA billing usage complete", "Usage is complete for " + p.id());
            return;
        }
        Instant lastJob = UsageReader.lastSuccessfulJob();
        if (lastJob == null || lastJob.isBefore(p.endUtc().minusSeconds(2))) {
            String since = ctx.cursor();
            long first = since == null ? now.getEpochSecond() : Long.parseLong(since);
            if (since == null) {
                ctx.setCursor(String.valueOf(first));
            }
            if (now.getEpochSecond() - first > 24 * 3600) {
                alerts.raiseOnTransition("halopsa.billing.usage.incomplete", HaloAlerts.State.FAULT, "HaloPSA billing waiting for usage",
                        "The usage server has not completed " + p.id() + " for over 24 hours (last successful job " + lastJob + ")");
            }
            return;
        }
        ctx.setCursor(null);
        startRun(p.id(), "monthly", null);
    }

    /** A run left in collecting or applying by a restart: after two hours it is closed as failed or partially applied, so nothing waits on it for ever. */
    static void reapStuckRuns() {
        Instant cutoff = Instant.now().minus(Duration.ofHours(2));
        HaloDb.update("UPDATE cloud.halo_billing_run SET state = 'failed', error = 'interrupted: the run did not finish (management server restart?)' WHERE state = 'collecting' AND created < ?", cutoff);
        HaloDb.update("UPDATE cloud.halo_billing_run SET state = 'partially_applied', error = 'interrupted: the apply did not finish; apply again to continue' WHERE state = 'applying' AND approved < ?", cutoff);
    }

    // ------------------------------------------------------------------ PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> c = new ArrayList<>();
        c.add(ListHaloSkuMapsCmd.class);
        c.add(CreateHaloSkuMapCmd.class);
        c.add(UpdateHaloSkuMapCmd.class);
        c.add(DeleteHaloSkuMapCmd.class);
        c.add(ListHaloBillingLineClaimsCmd.class);
        c.add(ClaimHaloBillingLinesCmd.class);
        c.add(ReleaseHaloBillingLineClaimCmd.class);
        c.add(ListHaloBillingRunsCmd.class);
        c.add(ListHaloBillingLinesCmd.class);
        c.add(ListHaloBillingDetailCmd.class);
        c.add(ListHaloBillingQuantitiesCmd.class);
        c.add(CreateHaloBillingRunCmd.class);
        c.add(ApproveHaloBillingRunCmd.class);
        c.add(ApplyHaloBillingRunCmd.class);
        c.add(CancelHaloBillingRunCmd.class);
        return c;
    }

    @Override
    public String getConfigComponentName() {
        return HaloBillingService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return new ConfigKey<?>[] {BillingMode, RunDay, RunHour, ApplyAdjustments, LegacyRetired, MeteredDescriptionField};
    }
}
