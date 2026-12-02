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
package org.apache.cloudstack.licensing.report;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.core.LicensingAccess;
import org.apache.cloudstack.licensing.core.LicensingConfig;
import org.apache.cloudstack.licensing.core.SchemaInstaller;
import org.apache.cloudstack.licensing.engine.PeriodQuantities;
import org.apache.cloudstack.licensing.engine.UsageManager;
import org.apache.cloudstack.licensing.report.ReportBuilder.Adjustment;
import org.apache.cloudstack.licensing.report.ReportBuilder.Directory;
import org.apache.cloudstack.licensing.report.ReportBuilder.Exemption;
import org.apache.cloudstack.licensing.report.ReportBuilder.Line;
import org.apache.cloudstack.licensing.report.ReportBuilder.Note;
import org.apache.cloudstack.licensing.report.ReportBuilder.ProductQty;
import org.apache.cloudstack.licensing.report.ReportBuilder.Qty;
import org.apache.cloudstack.licensing.report.ReportStore.AdjustmentStat;
import org.apache.cloudstack.licensing.report.ReportStore.DayRow;
import org.apache.cloudstack.licensing.report.ReportStore.ExemptionRow;
import org.apache.cloudstack.licensing.report.ReportStore.ReportRow;
import org.apache.cloudstack.licensing.report.api.command.CreateSplaReportAdjustmentCmd;
import org.apache.cloudstack.licensing.report.api.command.ExportSplaReportCmd;
import org.apache.cloudstack.licensing.report.api.command.FinalizeSplaReportCmd;
import org.apache.cloudstack.licensing.report.api.command.GenerateSplaReportCmd;
import org.apache.cloudstack.licensing.report.api.command.ListSplaReportLinesCmd;
import org.apache.cloudstack.licensing.report.api.command.ListSplaReportsCmd;
import org.apache.cloudstack.licensing.report.api.response.SplaAdjustmentResponse;
import org.apache.cloudstack.licensing.report.api.response.SplaReportExportResponse;
import org.apache.cloudstack.licensing.report.api.response.SplaReportLineResponse;
import org.apache.cloudstack.licensing.report.api.response.SplaReportResponse;
import org.apache.cloudstack.managed.context.ManagedContextRunnable;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.user.UserVO;
import com.cloud.user.dao.UserDao;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.cloud.utils.concurrency.NamedThreadFactory;
import com.cloud.utils.db.GlobalLock;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.dao.VMInstanceDao;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Monthly SPLA report: generate, finalise (immutable), export, adjustments, due-day alert (DESIGN 8). Quantities come only from {@code UsageManager}. */
public class ReportManagerImpl extends ManagerBase implements ReportService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(ReportManagerImpl.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long ALERT_START_DELAY_SECONDS = 300L;
    private static final long ALERT_INTERVAL_SECONDS = 3600L;
    private static final BigDecimal MAX_ADJUSTMENT = new BigDecimal("1000000");

    @Inject
    private ReportStore store;
    @Inject
    private UsageManager usage;
    @Inject
    private ProductStore products;
    @Inject
    private ClientResolver clients;
    @Inject
    private LicensingAccess access;
    @Inject
    private HistoryService history;
    @Inject
    private ReportDueAlert dueAlert;
    @Inject
    private DomainDao domainDao;
    @Inject
    private VMInstanceDao vmDao;
    @Inject
    private UserDao userDao;

    private ScheduledExecutorService executor;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        return true;
    }

    @Override
    public synchronized boolean start() {
        executor = Executors.newSingleThreadScheduledExecutor(new NamedThreadFactory("LicensingReportAlert"));
        executor.scheduleWithFixedDelay(new ManagedContextRunnable() {
            @Override
            protected void runInContext() {
                try {
                    if (Boolean.TRUE.equals(LicensingConfig.Enabled.value())) {
                        withLock(() -> dueAlert.run(Instant.now()));
                    }
                } catch (RuntimeException e) {
                    LOG.warn("Licensing report due-day check failed, will retry: {}", e.getMessage());
                    LOG.debug("Licensing report due-day check failure", e);
                }
            }
        }, ALERT_START_DELAY_SECONDS, ALERT_INTERVAL_SECONDS, TimeUnit.SECONDS);
        return true;
    }

    @Override
    public synchronized boolean stop() {
        if (executor != null) {
            executor.shutdownNow();
        }
        return true;
    }

    private static void withLock(Runnable r) {
        GlobalLock lock = GlobalLock.getInternLock("licensing.report.due");
        try {
            if (lock.lock(0)) {
                try {
                    r.run();
                } finally {
                    lock.unlock();
                }
            }
        } finally {
            lock.releaseRef();
        }
    }

    // ---------------------------------------------------------------- list

    @Override
    public List<SplaReportResponse> listReports(String id, String period, String state) {
        access.requireAdmin();
        Map<Long, Integer> counts = store.lineCounts();
        Map<String, AdjustmentStat> adj = store.adjustmentStats();
        List<SplaReportResponse> out = new ArrayList<>();
        for (ReportRow r : store.all()) {
            if ((id != null && !id.equals(r.uuid)) || (period != null && !period.equals(r.periodKey)) || (state != null && !state.equalsIgnoreCase(r.state))) {
                continue;
            }
            AdjustmentStat a = adj.get(r.periodKey);
            out.add(toResponse(r, counts.getOrDefault(r.id, 0), a == null ? 0 : a.count));
        }
        return out;
    }

    @Override
    public List<SplaReportLineResponse> listLines(String id, String section, String productKey) {
        access.requireAdmin();
        ReportRow r = require(id);
        List<SplaReportLineResponse> out = new ArrayList<>();
        for (Line l : store.lines(r.id)) {
            if ((section != null && !section.equals(l.section)) || (productKey != null && !productKey.equals(l.productKey))) {
                continue;
            }
            SplaReportLineResponse x = new SplaReportLineResponse();
            x.setSection(l.section);
            x.setProductkey(l.productKey);
            x.setProductversion(l.productVersion);
            x.setProductname(l.productName);
            x.setPartnumber(l.partNumber);
            x.setUnit(l.unit);
            x.setHaloclientid(l.haloClientId);
            x.setClient(l.clientName);
            x.setDomainids(l.domainIds);
            x.setQuantity(ReportBuilder.plain(l.quantity));
            x.setVmcount(l.vmCount);
            x.setBasisnote(l.basisNote);
            x.setAdjustsperiod(l.adjustsPeriod);
            x.setDetail(l.detail);
            out.add(x);
        }
        return out;
    }

    private ReportRow require(String id) {
        ReportRow r = store.byUuid(id);
        if (r == null) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Unknown report " + id);
        }
        return r;
    }

    private SplaReportResponse toResponse(ReportRow r, int lines, int adjustments) {
        SplaReportResponse x = new SplaReportResponse();
        x.setId(r.uuid);
        x.setPeriod(r.periodKey);
        x.setPeriodfrom(r.from.toString());
        x.setPeriodto(r.to.toString());
        x.setState(r.state);
        x.setGenerated(r.generated == null ? null : Date.from(r.generated));
        x.setGeneratedby(username(r.generatedBy));
        x.setFinalised(r.finalised == null ? null : Date.from(r.finalised));
        x.setFinalisedby(username(r.finalisedBy));
        x.setExportsha256(r.exportSha256);
        x.setLinecount(lines);
        x.setAdjustmentcount(adjustments);
        x.setExceptions(r.exceptionsJson);
        return x;
    }

    // ---------------------------------------------------------------- generate

    @Override
    public SplaReportResponse generate(String period) {
        access.requireAdmin();
        LocalDate[] range = UsageManager.periodDays(period);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (today.isBefore(range[1])) {
            throw refuse("The period " + period + " has not ended: it ends at 00:00 GMT on " + range[1]);
        }
        LocalDate last = range[1].minusDays(1);
        if (!usage.dayClosed(last)) {
            throw refuse("The last day of " + period + " (" + last + ") is not evaluated yet. Run refreshSplaUsage day=" + last + " or wait for the sampler.");
        }
        ReportRow existing = store.byPeriod(period);
        if (existing != null && existing.isFinal()) {
            throw refuse("The report of " + period + " is final and is never rebuilt. Record a correction in a later period instead.");
        }
        List<DayRow> days = store.days(range[0], range[1]);
        List<Note> dayNotes = dayNotes(range, days);
        Map<String, Product> catalogue = catalogueAt(last);
        List<ProductQty> results = new ArrayList<>();
        for (UsageManager.ProductPeriod pp : usage.periodResults(period, PeriodQuantities.Kind.REPORT, null, null)) {
            Map<Long, Qty> by = new LinkedHashMap<>();
            for (Map.Entry<Long, PeriodQuantities.Result> e : pp.byDomain.entrySet()) {
                PeriodQuantities.Result q = e.getValue();
                by.put(e.getKey(), new Qty(q.quantity, q.units, q.exceptionCodes, q.daysNoCount));
            }
            results.add(new ProductQty(pp.product, by));
        }
        Directory dir = clients.at(range[1].atStartOfDay().toInstant(ZoneOffset.UTC).minusSeconds(1));
        List<Adjustment> adjustments = store.adjustments(period);
        ReportBuilder.Result built = ReportBuilder.build(results, catalogue, dir, adjustments, exemptions(range), dayNotes);
        Instant now = Instant.now();
        String uuid = store.saveDraft(period, range[0], range[1], now, access.callerUserId(), json(built.versions), json(exceptionList(built.exceptions)), built.lines);
        history.record("report", uuid, "SPLA.REPORT.GENERATE", "Generated the draft of " + period + ": " + built.lines.size() + " lines, " + adjustments.size() + " adjustment(s)", access.callerUserId());
        event("SPLA.REPORT.GENERATE", "Generated the SPLA report draft of " + period);
        ReportRow row = store.byUuid(uuid);
        return toResponse(row, built.lines.size(), adjustments.size());
    }

    private List<Note> dayNotes(LocalDate[] range, List<DayRow> days) {
        List<Note> out = new ArrayList<>();
        Map<LocalDate, DayRow> by = new TreeMap<>();
        for (DayRow d : days) {
            by.put(d.day, d);
        }
        for (LocalDate d = range[0]; d.isBefore(range[1]); d = d.plusDays(1)) {
            DayRow r = by.get(d);
            if (r == null) {
                out.add(new Note(null, "day " + d, "day_missing", "no evaluation recorded for this day"));
            } else if (!r.closed) {
                out.add(new Note(null, "day " + d, "day_not_closed", "the day was never closed"));
            } else if (r.gapFilled) {
                out.add(new Note(null, "day " + d, "gap_filled", "no samples that day; completed from the previous day"));
            }
        }
        return out;
    }

    /** Each product key at the version in force on the last day of the period, or its highest version when it ended before. */
    private Map<String, Product> catalogueAt(LocalDate last) {
        Map<String, Product> m = new TreeMap<>();
        for (Product p : products.all()) {
            Product cur = m.get(p.key);
            if (cur == null || p.inForceOn(last) || (!cur.inForceOn(last) && cur.version < p.version)) {
                m.put(p.key, p);
            }
        }
        return m;
    }

    private List<Exemption> exemptions(LocalDate[] range) {
        List<Exemption> out = new ArrayList<>();
        for (ExemptionRow e : store.exemptions(range[0], range[1])) {
            Exemption x = e.exemption;
            String domain = e.domainId == null ? null : domainName(e.domainId);
            if (e.vmId != null) {
                VMInstanceVO vm = vmDao.findByIdIncludingRemoved(e.vmId);
                x.subject = "VM " + (vm == null ? "#" + e.vmId : vm.getHostName()) + (domain == null ? "" : " (" + domain + ")");
            } else {
                x.subject = "Domain " + (domain == null ? "?" : domain);
            }
            out.add(x);
        }
        return out;
    }

    private String domainName(long id) {
        Domain d = domainDao.findByIdIncludingRemoved(id);
        return d == null ? "domain#" + id : d.getName();
    }

    private static List<Map<String, String>> exceptionList(List<Note> notes) {
        List<Map<String, String>> out = new ArrayList<>();
        for (Note n : notes) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("product", n.productKey);
            m.put("subject", n.subject);
            m.put("code", n.code);
            m.put("detail", n.detail);
            out.add(m);
        }
        return out;
    }

    private static List<Note> notesOf(String exceptionsJson) {
        List<Note> out = new ArrayList<>();
        if (exceptionsJson == null) {
            return out;
        }
        try {
            for (JsonNode n : MAPPER.readTree(exceptionsJson)) {
                out.add(new Note(text(n, "product"), text(n, "subject"), text(n, "code"), text(n, "detail")));
            }
        } catch (IOException e) {
            throw new ServerApiException(ApiErrorCode.INTERNAL_ERROR, "The stored exceptions of the report are unreadable: " + e.getMessage());
        }
        return out;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String json(Object o) {
        try {
            return MAPPER.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new ServerApiException(ApiErrorCode.INTERNAL_ERROR, "Cannot encode the report: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- finalise

    @Override
    public SplaReportResponse finalise(String id) {
        access.requireAdmin();
        ReportRow r = require(id);
        if (r.isFinal()) {
            throw refuse("The report of " + r.periodKey + " is already final");
        }
        for (DayRow d : store.days(r.from, r.to)) {
            if (d.evaluated != null && d.evaluated.isAfter(r.generated)) {
                throw refuse("Day " + d.day + " was evaluated again after this draft was generated. Generate the report again, review it, then finalise.");
            }
        }
        AdjustmentStat adj = store.adjustmentStats().get(r.periodKey);
        if (adj != null && adj.latest != null && adj.latest.isAfter(r.generated)) {
            throw refuse("An adjustment was added after this draft was generated. Generate the report again, review it, then finalise.");
        }
        List<Line> lines = store.lines(r.id);
        byte[] zip = ReportExporter.zip(new ReportExporter.Header(r.periodKey, r.from, r.to, "final", r.generated), lines, notesOf(r.exceptionsJson));
        String sha = ReportExporter.sha256(zip);
        if (!store.finalise(r.id, Instant.now(), access.callerUserId(), sha, zip)) {
            throw refuse("The report of " + r.periodKey + " was finalised by someone else first");
        }
        history.record("report", r.uuid, "SPLA.REPORT.FINALIZE", "Finalised " + r.periodKey + " (export " + sha + ")", access.callerUserId());
        event("SPLA.REPORT.FINALIZE", "Finalised the SPLA report of " + r.periodKey);
        return toResponse(store.byUuid(r.uuid), lines.size(), adj == null ? 0 : adj.count);
    }

    // ---------------------------------------------------------------- export

    @Override
    public SplaReportExportResponse export(String id, String format) {
        access.requireAdmin();
        if (format != null && !"csv".equalsIgnoreCase(format)) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "format must be csv");
        }
        ReportRow r = require(id);
        byte[] zip;
        if (r.isFinal()) {
            zip = store.zip(r.id);
            if (zip == null || !ReportExporter.sha256(zip).equals(r.exportSha256)) {
                throw new ServerApiException(ApiErrorCode.INTERNAL_ERROR, "The stored export of " + r.periodKey + " does not match its recorded hash");
            }
        } else {
            zip = ReportExporter.zip(new ReportExporter.Header(r.periodKey, r.from, r.to, "draft", r.generated), store.lines(r.id), notesOf(r.exceptionsJson));
        }
        SplaReportExportResponse x = new SplaReportExportResponse();
        x.setFilename("spla-report-" + r.periodKey.substring("halo:".length()) + (r.isFinal() ? "" : "-draft") + ".zip");
        x.setContenttype("application/zip");
        x.setState(r.state);
        x.setSha256(ReportExporter.sha256(zip));
        x.setSize((long) zip.length);
        x.setData(Base64.getEncoder().encodeToString(zip));
        return x;
    }

    // ---------------------------------------------------------------- adjustments

    @Override
    public SplaAdjustmentResponse createAdjustment(String period, String adjustsPeriod, String productKey, String domainUuid, String quantity, String reason) {
        access.requireAdmin();
        UsageManager.periodDays(period);
        UsageManager.periodDays(adjustsPeriod);
        if (adjustsPeriod.compareTo(period) >= 0) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "adjustsperiod must be an earlier period than period");
        }
        ReportRow target = store.byPeriod(adjustsPeriod);
        if (target == null || !target.isFinal()) {
            throw refuse("Only a final period is corrected by an adjustment; " + adjustsPeriod + " has no final report. Regenerate its draft instead.");
        }
        ReportRow current = store.byPeriod(period);
        if (current != null && current.isFinal()) {
            throw refuse("The report of " + period + " is final. Put the adjustment into a later period.");
        }
        Product p = products.latest(productKey);
        if (p == null) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Unknown product " + productKey);
        }
        if (!p.reportable) {
            throw refuse("Adjustments are for reportable products; " + productKey + " is not reported");
        }
        BigDecimal q = parseQuantity(quantity);
        if (StringUtils.isBlank(reason)) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "reason is required");
        }
        Long domainId = null;
        if (domainUuid != null) {
            Domain d = domainDao.findByUuid(domainUuid);
            if (d == null) {
                throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Unknown domain " + domainUuid);
            }
            domainId = d.getId();
        }
        String uuid = store.insertAdjustment(period, adjustsPeriod, productKey, domainId, q, reason.trim(), Instant.now(), access.callerUserId());
        String what = "Adjustment " + ReportBuilder.plain(q) + " " + productKey + " for " + adjustsPeriod + " in the report of " + period + ": " + reason.trim();
        history.record("adjustment", uuid, "SPLA.REPORT.ADJUST", what, access.callerUserId());
        event("SPLA.REPORT.ADJUST", what);
        SplaAdjustmentResponse x = new SplaAdjustmentResponse();
        x.setId(uuid);
        x.setPeriod(period);
        x.setAdjustsperiod(adjustsPeriod);
        x.setProductkey(productKey);
        x.setDomainid(domainUuid);
        x.setDomain(domainId == null ? null : domainName(domainId));
        x.setQuantity(ReportBuilder.plain(q));
        x.setReason(reason.trim());
        x.setCreated(new Date());
        x.setCreatedby(username(access.callerUserId()));
        return x;
    }

    private static BigDecimal parseQuantity(String s) {
        BigDecimal q;
        try {
            q = new BigDecimal(s.trim());
        } catch (RuntimeException e) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "quantity must be a number such as 4 or -2");
        }
        if (q.signum() == 0 || q.abs().compareTo(MAX_ADJUSTMENT) > 0) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "quantity must not be zero and at most 1000000 either way");
        }
        return q;
    }

    // ---------------------------------------------------------------- helpers

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    private String username(Long userId) {
        if (userId == null) {
            return null;
        }
        UserVO u = userDao.findByIdIncludingRemoved(userId);
        return u == null ? String.valueOf(userId) : u.getUsername();
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(access.callerUserId(), CallContext.current().getCallingAccount().getId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListSplaReportsCmd.class);
        cmds.add(GenerateSplaReportCmd.class);
        cmds.add(FinalizeSplaReportCmd.class);
        cmds.add(ListSplaReportLinesCmd.class);
        cmds.add(ExportSplaReportCmd.class);
        cmds.add(CreateSplaReportAdjustmentCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return ReportService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return ReportConfig.all();
    }
}
