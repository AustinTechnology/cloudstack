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
package org.apache.cloudstack.voice.cdr;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.halopsa.spi.BillingMeterRegistry;
import org.apache.cloudstack.halopsa.spi.BillingPeriod;
import org.apache.cloudstack.voice.carrier.CarrierCdr;
import org.apache.cloudstack.voice.carrier.VoiceCarrierDriver;
import org.apache.cloudstack.voice.carrier.VoiceProvider;
import org.apache.cloudstack.voice.cdr.CdrReconciler.Outcome;
import org.apache.cloudstack.voice.cdr.api.command.AcceptVoiceCdrReconciliationCmd;
import org.apache.cloudstack.voice.cdr.api.command.ListVoiceBillingPreviewCmd;
import org.apache.cloudstack.voice.cdr.api.command.ListVoiceCdrReconciliationsCmd;
import org.apache.cloudstack.voice.cdr.api.command.ListVoiceCdrsCmd;
import org.apache.cloudstack.voice.cdr.api.command.ListVoiceUnattributedCallsCmd;
import org.apache.cloudstack.voice.cdr.api.command.ListVoiceUsageCmd;
import org.apache.cloudstack.voice.cdr.api.response.VoiceBillingLineResponse;
import org.apache.cloudstack.voice.cdr.api.response.VoiceCdrReconcileResponse;
import org.apache.cloudstack.voice.cdr.api.response.VoiceCdrResponse;
import org.apache.cloudstack.voice.cdr.api.response.VoiceUsageResponse;
import org.apache.cloudstack.voice.core.ProviderStore;
import org.apache.cloudstack.voice.core.VoiceDb;
import org.apache.cloudstack.voice.core.VoiceDb.Row;
import org.apache.cloudstack.voice.core.VoiceServices;
import org.apache.cloudstack.voice.spi.AssignmentService;
import org.apache.cloudstack.voice.spi.HistoryService;
import org.apache.cloudstack.voice.spi.ResourceOwnerResolver;
import org.apache.cloudstack.voice.spi.SyncScheduler;
import org.apache.cloudstack.voice.spi.VoiceAccess;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.utils.component.ManagerBase;

/**
 * The CDR lane (DESIGN 6.1 to 6.2, 6.6 to 6.12): the {@code cdr} and {@code cdr_reconcile} streams, the HaloPSA meter source, and the Usage page's API.
 * Customers read only their own domain tree, through core's {@link VoiceAccess}; OTW cost, rate plan, attribution and the reconciliation list are Root
 * Admin only.
 */
public class VoiceCdrManagerImpl extends ManagerBase implements VoiceCdrService, Configurable, ResourceOwnerResolver {
    private static final Logger LOG = LogManager.getLogger(VoiceCdrManagerImpl.class);
    private static final int MAX_PAGE = 500;
    /** The invoice history import, on request only ({@link org.apache.cloudstack.voice.spi.SyncScheduler#ON_REQUEST}). */
    static final String HISTORY_STREAM = "cdr_history";
    private static final String TREE = "IN (SELECT dm.id FROM cloud.domain dm WHERE dm.removed IS NULL AND dm.path LIKE CONCAT((SELECT pm.path FROM cloud.domain pm WHERE pm.id = ?), '%'))";

    @Inject
    private ProviderStore providers;
    @Inject
    private SyncScheduler scheduler;
    @Inject
    private CdrIngest ingest;
    @Inject
    private CdrReconciler reconciler;
    @Inject
    private CdrRating rating;
    @Inject
    private CdrBilling billing;
    @Inject
    private VoiceMeterSource meterSource;
    @Inject
    private AssignmentService assignments;
    @Inject
    private VoiceServices services;
    @Inject
    private VoiceAccess access;
    @Inject
    private HistoryService history;
    @Inject
    private DomainDao domainDao;
    @Autowired(required = false)
    private List<VoiceCarrierDriver> drivers;
    @Autowired(required = false)
    private BillingMeterRegistry registry;

    @Override
    public boolean start() {
        scheduler.register("cdr", () -> providers.enabledIds(), () -> CdrConfig.seconds(CdrConfig.CdrInterval), ctx -> {
            String s = ingest.run(ctx.target(), carrier(ctx.target()));
            LOG.info("Voice CDR import: {}", s);
        });
        scheduler.register("cdr_reconcile", () -> providers.enabledIds(), () -> CdrConfig.seconds(CdrConfig.ReconcileInterval), ctx -> {
            Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            long provider = ctx.target();
            List<Outcome> done = reconciler.run(provider, carrier(provider), ctx.cursor(), CdrConfig.carrierZone(), new DbCdrLookups(assignments, services, provider), now,
                    CdrConfig.InvoiceAlertHours.value());
            if (done != null) {
                java.util.Set<LocalDate> days = new java.util.HashSet<>();
                for (Outcome o : done) {
                    days.addAll(o.usageDays);
                }
                rating.ratePending(provider, days, Instant.now().truncatedTo(ChronoUnit.MILLIS));
                rating.rebuildUsage(days, now);
                ctx.setCursor(now.toString());
            }
        });
        // on request only (runVoiceSync stream=cdr_history): a zero interval is never scheduled, and adding a provider does not run it
        scheduler.register(HISTORY_STREAM, () -> providers.enabledIds(), () -> Duration.ZERO, ctx -> {
            Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            long provider = ctx.target();
            java.util.Set<LocalDate> days = new java.util.HashSet<>();
            int invoices = 0;
            int inserted = 0;
            for (Outcome o : reconciler.importHistory(provider, carrier(provider), CdrConfig.carrierZone(), new DbCdrLookups(assignments, services, provider), now)) {
                days.addAll(o.usageDays);
                invoices++;
                inserted += o.inserted;
            }
            rating.ratePending(provider, days, Instant.now().truncatedTo(ChronoUnit.MILLIS));
            rating.rebuildUsage(days, now);
            LOG.info("Voice CDR history: {} invoices fetched, {} calls inserted, {} usage days rebuilt", invoices, inserted, days.size());
        });
        if (registry != null) {
            registry.register(meterSource);
        } else {
            LOG.warn("The HaloPSA meter registry is not available: Voice cannot contribute billing lines");
        }
        return true;
    }

    private CarrierCdr carrier(long providerId) {
        VoiceProvider p = providers.load(providerId);
        if (p == null) {
            throw new IllegalStateException("Voice provider " + providerId + " is gone");
        }
        for (VoiceCarrierDriver d : drivers == null ? new ArrayList<VoiceCarrierDriver>() : drivers) {
            if (d.type().equals(p.type)) {
                return d.cdr(p);
            }
        }
        throw new IllegalStateException("No carrier driver for type " + p.type);
    }

    // ---------------------------------------------------------------- scope and parameters

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private void requireRoot() {
        if (!access.isRootAdmin()) {
            throw refuse("Only a Root Admin may do this");
        }
    }

    private DomainVO domainByAny(String id) {
        if (StringUtils.isBlank(id)) {
            return null;
        }
        DomainVO d = domainDao.findByUuid(id);
        if (d == null) {
            String path = id.startsWith("/") ? id : "/" + id;
            d = domainDao.findDomainByPath(path.endsWith("/") ? path : path + "/");
        }
        return d;
    }

    /** The domain whose tree is read: the one asked for, else the caller's; null means every domain (Root Admin only). */
    private Long scope(String domainId) {
        if (StringUtils.isBlank(domainId)) {
            if (access.isRootAdmin()) {
                return null;
            }
            long own = access.callerDomainId();
            access.requireRead(own);
            return own;
        }
        DomainVO d = domainByAny(domainId);
        if (d == null) {
            throw refuse("Domain not found: " + domainId);
        }
        access.requireRead(d.getId());
        return d.getId();
    }

    private static LocalDate day(String s, LocalDate dflt) {
        if (StringUtils.isBlank(s)) {
            return dflt;
        }
        try {
            return LocalDate.parse(s.trim());
        } catch (RuntimeException e) {
            throw refuse("Dates are yyyy-MM-dd: " + s);
        }
    }

    private static int limit(Long pageSize, int dflt) {
        return pageSize == null || pageSize <= 0 ? dflt : (int) Math.min(pageSize, MAX_PAGE);
    }

    private static long offset(Long startIndex) {
        return startIndex == null || startIndex < 0 ? 0 : startIndex;
    }

    private DomainVO domain(Long id, Map<Long, DomainVO> cache) {
        if (id == null) {
            return null;
        }
        return cache.computeIfAbsent(id, k -> domainDao.findByIdIncludingRemoved(k));
    }

    // ---------------------------------------------------------------- call records

    @Override
    public ListResponse<VoiceCdrResponse> listCdrs(String domainId, String startDate, String endDate, String keyword, String direction, String category, String trunk, Long startIndex,
            Long pageSize) {
        Long scope = scope(domainId);
        StringBuilder where = new StringBuilder();
        List<Object> args = new ArrayList<>();
        if (scope != null) {
            where.append(" AND c.domain_id ").append(TREE);
            args.add(scope);
        }
        if (StringUtils.isNotBlank(direction)) {
            where.append(" AND c.direction = ?");
            args.add(direction.toLowerCase());
        }
        if (StringUtils.isNotBlank(category)) {
            where.append(" AND c.category = ?");
            args.add(category);
        }
        if (StringUtils.isNotBlank(trunk)) {
            where.append(" AND c.sip_auth_user = ?");
            args.add(trunk);
        }
        String digits = keyword == null ? "" : keyword.replaceAll("\\D", "");
        if (!digits.isEmpty()) {
            where.append(" AND (c.source LIKE ? OR c.destination LIKE ?)");
            args.add("%" + digits + "%");
            args.add("%" + digits + "%");
        }
        return page(where.toString(), args, startDate, endDate, LocalDate.now(CdrTime.PERTH).minusDays(7), startIndex, pageSize);
    }

    @Override
    public ListResponse<VoiceCdrResponse> listUnattributed(String startDate, String endDate, Long startIndex, Long pageSize) {
        requireRoot();
        return page(" AND c.attribution = 'none'", new ArrayList<>(), startDate, endDate, LocalDate.now(CdrTime.PERTH).minusDays(30), startIndex, pageSize);
    }

    private ListResponse<VoiceCdrResponse> page(String where, List<Object> args, String startDate, String endDate, LocalDate defaultStart, Long startIndex, Long pageSize) {
        LocalDate start = day(startDate, defaultStart);
        LocalDate end = day(endDate, LocalDate.now(CdrTime.PERTH));
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) > 30) {
            throw refuse("Choose a date range of at most 31 days");
        }
        Instant from = start.atStartOfDay(CdrTime.PERTH).toInstant();
        Instant to = end.plusDays(1).atStartOfDay(CdrTime.PERTH).toInstant();
        boolean admin = access.isRootAdmin();
        boolean trunks = VoiceDb.tableExists("voice_trunk");
        String from0 = " FROM cloud.voice_cdr c" + (trunks ? " LEFT JOIN cloud.voice_trunk t ON t.id = c.trunk_id" : "") + " WHERE c.start_utc >= ? AND c.start_utc < ?" + where;
        List<Object> a = new ArrayList<>();
        a.add(from);
        a.add(to);
        a.addAll(args);
        Row total = VoiceDb.queryOne("SELECT COUNT(*) AS n" + from0, a.toArray());
        List<Object> a2 = new ArrayList<>(a);
        a2.add(limit(pageSize, 100));
        a2.add(offset(startIndex));
        Map<Long, DomainVO> cache = new HashMap<>();
        List<VoiceCdrResponse> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT c.*" + (trunks ? ", t.sip_user AS t_sip, t.alias AS t_alias" : "") + from0 + " ORDER BY c.start_utc DESC, c.id DESC LIMIT ? OFFSET ?", a2.toArray())) {
            out.add(toResponse(r, admin, trunks, cache));
        }
        ListResponse<VoiceCdrResponse> resp = new ListResponse<>();
        resp.setResponses(out, total == null ? out.size() : (int) total.lng("n", 0));
        return resp;
    }

    private VoiceCdrResponse toResponse(Row r, boolean admin, boolean trunks, Map<Long, DomainVO> cache) {
        VoiceCdrResponse v = new VoiceCdrResponse();
        boolean outbound = "outbound".equals(r.str("direction"));
        v.setId(String.valueOf(r.lng("id", 0)));
        v.setStartTime(Date.from(r.instant("start_utc")));
        v.setDirection(r.str("direction"));
        v.setState(r.str("state"));
        v.setDuration(r.integer("duration_s", 0));
        v.setSource(r.str("source"));
        v.setDestination(r.str("destination"));
        v.setCategory(r.str("category"));
        v.setTrunk(trunks && r.str("t_sip") != null ? r.str("t_sip") : r.str("sip_auth_user"));
        v.setTrunkAlias(trunks ? r.str("t_alias") : null);
        v.setDid(outbound ? (r.str("divert_did") != null ? r.str("divert_did") : r.str("source")) : r.str("destination"));
        DomainVO d = domain(r.lng("domain_id"), cache);
        v.setDomainId(d == null ? null : d.getUuid());
        v.setDomainName(d == null ? null : d.getName());
        v.setChargeEx(r.str("charge_ex"));
        v.setIncluded(r.integer("plan_seconds", 0) > 0);
        v.setBilled(r.get("bill_snapshot_id") != null);
        if (admin) {
            v.setRatePlan(r.str("rateplan"));
            v.setCostEx(r.str("cost_ex"));
            v.setAttribution(r.str("attribution"));
            v.setOrigin(r.str("origin"));
            v.setInvoiceNumber(r.str("invoice_number"));
            v.setRateError(r.str("rate_error"));
            v.setException(r.str("exception"));
        }
        return v;
    }

    // ---------------------------------------------------------------- usage

    @Override
    public ListResponse<VoiceUsageResponse> listUsage(String domainId, String startDate, String endDate, boolean byTrunk, Long startIndex, Long pageSize) {
        Long scope = scope(domainId);
        LocalDate start = day(startDate, LocalDate.now(CdrTime.PERTH).minusDays(30));
        LocalDate end = day(endDate, LocalDate.now(CdrTime.PERTH));
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) > 400) {
            throw refuse("Choose a date range of at most 400 days");
        }
        boolean admin = access.isRootAdmin();
        List<Object> args = new ArrayList<>();
        args.add(java.sql.Date.valueOf(start));
        args.add(java.sql.Date.valueOf(end));
        args.add(byTrunk ? "trunk" : "domain");
        String where = "";
        if (scope != null) {
            where = " AND u.domain_id " + TREE;
            args.add(scope);
        }
        boolean trunks = byTrunk && VoiceDb.tableExists("voice_trunk");
        args.add(Math.min(20000, pageSize == null ? 20000 : Math.max(1, pageSize.intValue())));
        args.add(offset(startIndex));
        Map<Long, DomainVO> cache = new HashMap<>();
        List<VoiceUsageResponse> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT u.*" + (trunks ? ", t.sip_user AS t_sip" : "") + " FROM cloud.voice_usage_daily u" + (trunks ? " LEFT JOIN cloud.voice_trunk t ON CAST(t.id AS CHAR) = u.subject_key" : "")
                + " WHERE u.usage_day BETWEEN ? AND ? AND u.subject_type = ?" + where + " ORDER BY u.usage_day DESC, u.domain_id, u.category LIMIT ? OFFSET ?", args.toArray())) {
            VoiceUsageResponse v = new VoiceUsageResponse();
            v.setDay(r.str("usage_day").substring(0, 10));
            DomainVO d = domain(r.lng("domain_id"), cache);
            v.setDomainId(d == null ? null : d.getUuid());
            v.setDomainName(d == null ? null : d.getName());
            v.setSubjectType(r.str("subject_type"));
            v.setTrunk(trunks ? r.str("t_sip") : null);
            v.setCategory(r.str("category"));
            v.setCalls(r.lng("calls", 0));
            v.setSeconds(r.lng("seconds", 0));
            v.setChargeEx(r.str("charge_ex"));
            v.setCostEx(admin ? r.str("cost_ex") : null);
            out.add(v);
        }
        ListResponse<VoiceUsageResponse> resp = new ListResponse<>();
        resp.setResponses(out, out.size());
        return resp;
    }

    // ---------------------------------------------------------------- billing preview

    @Override
    public ListResponse<VoiceBillingLineResponse> listBillingPreview(String domainId, String period) {
        Long scope = scope(domainId);
        YearMonth ym;
        try {
            ym = StringUtils.isBlank(period) ? YearMonth.now(ZoneOffset.UTC) : YearMonth.parse(period.trim());
        } catch (RuntimeException e) {
            throw refuse("The period is a GMT month, yyyy-MM");
        }
        Instant from = ym.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = ym.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        String key = "halo:" + ym;
        BillingPeriod bp = new BillingPeriod(key, from, to);
        Map<Long, CdrBilling.DomainBill> bills = billing.compute(from, to, null, Instant.now().truncatedTo(ChronoUnit.MILLIS), null);
        Map<Long, String> applied = new HashMap<>();
        for (Row s : VoiceDb.query("SELECT * FROM cloud.voice_bill_snapshot WHERE period_key = ? AND state = 'applied'", key)) {
            long dom = s.lng("domain_id", 0);
            applied.put(dom, "applied");
            bills.put(dom, fromSnapshot(s));
        }
        Map<Long, DomainVO> cache = new HashMap<>();
        List<VoiceBillingLineResponse> out = new ArrayList<>();
        for (CdrBilling.DomainBill b : bills.values()) {
            if (b.empty() || !inScope(b.domainId, scope)) {
                continue;
            }
            DomainVO d = domain(b.domainId, cache);
            String state = applied.getOrDefault(b.domainId, "pending");
            List<String> reasons = "applied".equals(state) ? new ArrayList<String>() : billing.notReadyReasons(bp, b.domainId, CdrConfig.NetsipRetired.value());
            if (b.calls > 0 || b.amount.signum() != 0) {
                out.add(line(d, bp, "calls", CdrBilling.CALLS_METER, BigDecimal.ONE, BillingMath.cents(b.amount), BillingMath.cents(b.amount),
                        BillingMath.callDescription(b.calls, b.seconds, 0, 0), reasons, state));
            }
            if (b.lateRows > 0) {
                out.add(line(d, bp, "trueup", CdrBilling.CALLS_METER, BigDecimal.ONE, BillingMath.cents(b.lateAmount), BillingMath.cents(b.lateAmount),
                        b.lateCalls + (b.lateCalls == 1 ? " late call (" : " late calls (") + CdrTime.hms(b.lateSeconds) + ") from earlier periods", reasons, state));
            }
            for (BillingMath.DidLine l : b.did) {
                out.add(line(d, bp, "did", "voice.did." + l.type, l.quantity, l.unitPriceEx, BillingMath.cents(l.quantity.multiply(l.unitPriceEx)), l.description, reasons, state));
            }
        }
        ListResponse<VoiceBillingLineResponse> resp = new ListResponse<>();
        resp.setResponses(out, out.size());
        return resp;
    }

    private boolean inScope(long domainId, Long scope) {
        if (scope == null) {
            return access.isRootAdmin();
        }
        return domainId == scope || domainDao.isChildDomain(scope, domainId);
    }

    private static VoiceBillingLineResponse line(DomainVO d, BillingPeriod p, String kind, String item, BigDecimal qty, BigDecimal unit, BigDecimal amount, String desc,
            List<String> reasons, String state) {
        VoiceBillingLineResponse v = new VoiceBillingLineResponse();
        v.setDomainId(d == null ? null : d.getUuid());
        v.setDomainName(d == null ? null : d.getName());
        v.setPeriod(p.key());
        v.setPeriodFrom(Date.from(p.from()));
        v.setPeriodTo(Date.from(p.to()));
        v.setKind(kind);
        v.setItem(item);
        v.setQuantity(qty.stripTrailingZeros().toPlainString());
        v.setUnitPriceEx(unit.toPlainString());
        v.setAmountEx(amount.toPlainString());
        v.setDescription(desc);
        v.setReady(reasons.isEmpty());
        v.setReasons(String.join("; ", reasons));
        v.setState(state);
        return v;
    }

    /** A period already applied: what was billed, from the frozen snapshot. */
    private static CdrBilling.DomainBill fromSnapshot(Row s) {
        CdrBilling.DomainBill b = new CdrBilling.DomainBill();
        b.domainId = s.lng("domain_id", 0);
        b.calls = s.lng("calls", 0);
        b.rows = b.calls;
        b.seconds = s.lng("seconds", 0);
        b.amount = new BigDecimal(s.str("amount_ex"));
        b.lateCalls = s.lng("trueup_calls", 0);
        b.lateRows = b.lateCalls;
        b.lateSeconds = s.lng("trueup_seconds", 0);
        b.lateAmount = new BigDecimal(s.str("trueup_amount_ex"));
        String json = s.str("did_lines_json");
        if (json != null) {
            try {
                for (com.fasterxml.jackson.databind.JsonNode n : new com.fasterxml.jackson.databind.ObjectMapper().readTree(json)) {
                    b.did.add(BillingMath.didLine(n.get("type").asText(), java.util.Collections.singletonMap(n.get("unit_price_ex").decimalValue(), n.get("quantity").asInt())));
                }
            } catch (java.io.IOException | RuntimeException e) {
                LOG.debug("Voice snapshot DID lines unreadable: {}", e.getMessage());
            }
        }
        return b;
    }

    // ---------------------------------------------------------------- reconciliation

    @Override
    public ListResponse<VoiceCdrReconcileResponse> listReconciliations(Long startIndex, Long pageSize) {
        requireRoot();
        List<VoiceCdrReconcileResponse> out = new ArrayList<>();
        for (Row r : VoiceDb.query("SELECT * FROM cloud.voice_cdr_reconcile ORDER BY invoice_date DESC, id DESC LIMIT ? OFFSET ?", limit(pageSize, 100), offset(startIndex))) {
            VoiceCdrReconcileResponse v = new VoiceCdrReconcileResponse();
            v.setId(r.str("uuid"));
            v.setInvoice(r.str("invoice_number"));
            v.setInvoiceDate(r.str("invoice_date") == null ? null : r.str("invoice_date").substring(0, 10));
            v.setPeriodFrom(r.instant("period_from") == null ? null : Date.from(r.instant("period_from")));
            v.setPeriodTo(r.instant("period_to") == null ? null : Date.from(r.instant("period_to")));
            v.setInvoiceRows(r.integer("invoice_rows", 0));
            v.setPresentRows(r.integer("present_rows", 0));
            v.setInsertedRows(r.integer("inserted_rows", 0));
            v.setInsertedInClosedPeriods(r.integer("inserted_in_closed_periods", 0));
            v.setExtraRows(r.integer("extra_rows", 0));
            v.setInvoiceTotal(r.str("invoice_total"));
            v.setCdrTotal(r.str("cdr_total"));
            v.setState(r.str("state"));
            v.setDetail(r.str("detail"));
            v.setAcceptReason(r.str("accept_reason"));
            v.setCreated(Date.from(r.instant("created")));
            out.add(v);
        }
        ListResponse<VoiceCdrReconcileResponse> resp = new ListResponse<>();
        resp.setResponses(out, out.size());
        return resp;
    }

    @Override
    public boolean acceptReconciliation(String id, String reason) {
        requireRoot();
        if (StringUtils.isBlank(reason)) {
            throw refuse("A reason is required");
        }
        int n = VoiceDb.update("UPDATE cloud.voice_cdr_reconcile SET state = 'accepted', accepted_by = ?, accept_reason = ? WHERE uuid = ? AND state = 'mismatch'", access.callerUserId(),
                StringUtils.abbreviate(reason, 255), id);
        if (n > 0) {
            history.record("cdr_reconcile", id, EVENT_RECONCILE_ACCEPT, "Accepted: " + StringUtils.abbreviate(reason, 255), access.callerUserId());
        }
        return n > 0;
    }

    // ---------------------------------------------------------------- ResourceOwnerResolver

    @Override
    public boolean handles(String resourceType) {
        return "usage".equals(resourceType);
    }

    @Override
    public Long domainOf(String resourceType, String resourceUuid) {
        DomainVO d = domainDao.findByUuid(resourceUuid);
        return d == null ? null : d.getId();
    }

    // ---------------------------------------------------------------- plugin plumbing

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListVoiceCdrsCmd.class);
        cmds.add(ListVoiceUnattributedCallsCmd.class);
        cmds.add(ListVoiceUsageCmd.class);
        cmds.add(ListVoiceBillingPreviewCmd.class);
        cmds.add(ListVoiceCdrReconciliationsCmd.class);
        cmds.add(AcceptVoiceCdrReconciliationCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return VoiceCdrService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return CdrConfig.all();
    }
}
