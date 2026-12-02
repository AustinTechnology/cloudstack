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
package org.apache.cloudstack.licensing.core;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;
import javax.naming.ConfigurationException;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.framework.config.Configurable;
import org.apache.cloudstack.licensing.assign.Assignment;
import org.apache.cloudstack.licensing.assign.AssignmentManager;
import org.apache.cloudstack.licensing.catalogue.CatalogueManager;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;
import org.apache.cloudstack.licensing.core.api.command.CreateSplaAssignmentCmd;
import org.apache.cloudstack.licensing.core.api.command.CreateSplaProductCmd;
import org.apache.cloudstack.licensing.core.api.command.EndSplaAssignmentCmd;
import org.apache.cloudstack.licensing.core.api.command.ImportSplaCatalogueCmd;
import org.apache.cloudstack.licensing.core.api.command.ListSplaAssignmentsCmd;
import org.apache.cloudstack.licensing.core.api.command.ListSplaHistoryCmd;
import org.apache.cloudstack.licensing.core.api.command.ListSplaProductsCmd;
import org.apache.cloudstack.licensing.core.api.command.ListSplaUsageCmd;
import org.apache.cloudstack.licensing.core.api.command.RefreshSplaUsageCmd;
import org.apache.cloudstack.licensing.core.api.command.RetireSplaProductCmd;
import org.apache.cloudstack.licensing.core.api.command.UpdateSplaProductCmd;
import org.apache.cloudstack.licensing.core.api.response.SplaAssignmentResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaHistoryResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaProductResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaRefreshResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaSeedResultResponse;
import org.apache.cloudstack.licensing.core.api.response.SplaUsageResponse;
import org.apache.cloudstack.licensing.engine.DayEvaluator;
import org.apache.cloudstack.licensing.engine.PeriodQuantities;
import org.apache.cloudstack.licensing.engine.SamplerScheduler;
import org.apache.cloudstack.licensing.engine.UsageManager;
import org.apache.cloudstack.licensing.spi.LicensingProviders;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;
import com.cloud.event.ActionEventUtils;
import com.cloud.event.EventVO;
import com.cloud.utils.component.ManagerBase;
import com.cloud.utils.component.PluggableService;
import com.cloud.user.dao.UserDao;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.dao.VMInstanceDao;

/**
 * The Licensing core manager (DESIGN 2, 3, 5, 7, 12): catalogue, assignments, daily counts, History. Every write is root-admin only and writes a CloudStack
 * event {@code SPLA.<OBJECT>.<ACTION>} and a History row. Reads by a Domain Admin or User are limited to their own domain tree and to domains where
 * {@code licensing.customer.view.enabled} is true. Refusals are {@link ServerApiException}, because a plain runtime exception is shown as "Internal error".
 */
public class LicensingManagerImpl extends ManagerBase implements LicensingService, PluggableService, Configurable {
    private static final Logger LOG = LogManager.getLogger(LicensingManagerImpl.class);
    private static final int DEFAULT_DAILY_DAYS = 31;

    @Inject
    private CatalogueManager catalogue;
    @Inject
    private ProductStore productStore;
    @Inject
    private AssignmentManager assignments;
    @Inject
    private UsageManager usage;
    @Inject
    private SamplerScheduler scheduler;
    @Inject
    private HistoryService history;
    @Inject
    private LicensingAccess access;
    @Inject
    private LicensingProviders providers;
    @Inject
    private DomainDao domainDao;
    @Inject
    private VMInstanceDao vmDao;
    @Inject
    private UserDao userDao;

    @Override
    public boolean configure(String name, Map<String, Object> params) throws ConfigurationException {
        super.configure(name, params);
        SchemaInstaller.installAll();
        return true;
    }

    @Override
    public boolean start() {
        scheduler.start();
        return true;
    }

    @Override
    public boolean stop() {
        scheduler.stop();
        return true;
    }

    // ---------------------------------------------------------------- products

    @Override
    public List<SplaProductResponse> listProducts(String id, String productKey, String family, String inForceOn, boolean includeEnded) {
        access.requireAdmin();
        List<SplaProductResponse> out = new ArrayList<>();
        Map<String, Integer> latest = new java.util.HashMap<>();
        for (Product p : productStore.all()) {
            latest.merge(p.key, p.version, Math::max);
        }
        for (Product p : catalogue.list(productKey, family, inForceOn == null ? null : date(inForceOn, "inforceon"), includeEnded || id != null)) {
            if (id != null && !id.equals(p.uuid)) {
                continue;
            }
            out.add(toResponse(p, latest.get(p.key) == p.version));
        }
        return out;
    }

    @Override
    public SplaProductResponse createProduct(String productKey, Map<String, String> spec, String validFrom) {
        access.requireAdmin();
        Product p = catalogue.create(spec, productKey, validFrom == null ? null : date(validFrom, "validfrom"), access.callerUserId());
        event("SPLA.PRODUCT.CREATE", "Created licence product " + p.key);
        return toResponse(p, true);
    }

    @Override
    public SplaProductResponse updateProduct(String id, Map<String, String> changes, String validFrom) {
        access.requireAdmin();
        Product p = catalogue.update(id, changes, validFrom == null ? null : date(validFrom, "validfrom"), access.callerUserId());
        event("SPLA.PRODUCT.UPDATE", "Changed licence product " + p.key + " v" + p.version);
        return toResponse(p, true);
    }

    @Override
    public SplaProductResponse retireProduct(String id, String validTo) {
        access.requireAdmin();
        Product p = catalogue.retire(id, validTo == null ? null : date(validTo, "validto"), access.callerUserId());
        event("SPLA.PRODUCT.RETIRE", "Retired licence product " + p.key);
        return toResponse(p, true);
    }

    @Override
    public List<SplaSeedResultResponse> importCatalogue(boolean dryRun) {
        access.requireAdmin();
        List<SplaSeedResultResponse> out = new ArrayList<>();
        for (CatalogueManager.SeedResult r : catalogue.importSeed(dryRun, access.callerUserId())) {
            SplaSeedResultResponse s = new SplaSeedResultResponse();
            s.setKind(r.kind);
            s.setProductKey(r.key);
            s.setAction(r.action);
            s.setDetail(r.detail);
            out.add(s);
        }
        if (!dryRun) {
            event("SPLA.CATALOGUE.IMPORT", "Imported the licence catalogue seed");
        }
        return out;
    }

    private SplaProductResponse toResponse(Product p, boolean latest) {
        SplaProductResponse r = new SplaProductResponse();
        r.setId(p.uuid);
        r.setProductKey(p.key);
        r.setVersion(p.version);
        r.setName(p.name);
        r.setFamily(p.family);
        r.setSplaPartNumber(p.splaPartNumber);
        r.setSplaDescription(p.splaDescription);
        r.setUnit(p.unit);
        r.setBasis(p.basis);
        r.setAssignScope(p.assignScope);
        r.setEdition(p.edition);
        r.setMinPerVm(p.minPerVm);
        r.setMinPerProcessor(p.minPerProcessor);
        r.setMinPerHost(p.minPerHost);
        r.setPackSize(p.packSize);
        r.setOsesPerSet(p.osesPerSet);
        r.setVmStateBasis(p.vmStateBasis);
        r.setDayWeighting(p.dayWeighting);
        r.setReportBasis(p.reportBasis);
        r.setBillingBasis(p.billingBasis);
        r.setImpliesKey(p.impliesKey);
        r.setReportable(p.reportable);
        r.setBillable(p.billable);
        r.setMeterKey(p.meterKey);
        r.setMeterDivisor(p.meterDivisor);
        r.setValidFrom(String.valueOf(p.validFrom));
        r.setValidTo(p.validTo == null ? null : p.validTo.toString());
        r.setState(p.state);
        r.setLatest(latest);
        r.setFrozen(providers.productVersionFrozen(p.key, p.version));
        return r;
    }

    // ---------------------------------------------------------------- assignments

    @Override
    public List<SplaAssignmentResponse> listAssignments(String productKey, String domainId, String vmId, String reason, String activeOn, boolean includeEnded) {
        AssignmentManager.Filter f = new AssignmentManager.Filter();
        f.productKey = productKey;
        f.reason = reason;
        f.includeEnded = includeEnded;
        f.activeOn = activeOn == null ? null : date(activeOn, "activeon");
        f.domainIds = readableDomains(domainId);
        if (vmId != null) {
            VMInstanceVO vm = vmDao.findByUuid(vmId);
            if (vm == null) {
                return new ArrayList<>();
            }
            f.vmId = vm.getId();
            if (!access.isRootAdmin()) {
                access.requireRead(vm.getDomainId());
            }
        }
        boolean admin = access.isRootAdmin();
        List<SplaAssignmentResponse> out = new ArrayList<>();
        for (Assignment a : assignments.list(f)) {
            out.add(toResponse(a, admin));
        }
        return out;
    }

    @Override
    public SplaAssignmentResponse createAssignment(Map<String, String> spec) {
        access.requireAdmin();
        Assignment a = assignments.create(spec, access.callerUserId());
        event("SPLA.ASSIGNMENT.CREATE", AssignmentManager.describe(a));
        return toResponse(a, true);
    }

    @Override
    public SplaAssignmentResponse endAssignment(String id, String validTo) {
        access.requireAdmin();
        Assignment a = assignments.end(id, validTo == null ? null : date(validTo, "validto"), access.callerUserId());
        event("SPLA.ASSIGNMENT.END", AssignmentManager.describe(a));
        return toResponse(a, true);
    }

    private SplaAssignmentResponse toResponse(Assignment a, boolean admin) {
        SplaAssignmentResponse r = new SplaAssignmentResponse();
        r.setId(a.uuid);
        r.setProductKey(a.productKey);
        r.setScope(a.scope);
        if (a.vmId != null) {
            VMInstanceVO vm = vmDao.findByIdIncludingRemoved(a.vmId);
            r.setVmId(vm == null ? null : vm.getUuid());
            r.setVmName(vm == null ? null : vm.getHostName());
        }
        Domain d = domainDao.findByIdIncludingRemoved(a.domainId);
        r.setDomainId(d == null ? null : d.getUuid());
        r.setDomainName(d == null ? null : d.getName());
        r.setQuantity(a.quantity == null ? null : a.quantity.stripTrailingZeros().toPlainString());
        r.setReport(a.report);
        r.setBill(a.bill);
        r.setReason(a.reason);
        r.setSaEndDate(a.saEndDate == null ? null : a.saEndDate.toString());
        r.setValidFrom(a.validFrom.toString());
        r.setValidTo(a.validTo == null ? null : a.validTo.toString());
        if (admin) {
            r.setAgreementRef(a.agreementRef);
            r.setNote(a.note);
            r.setCreatedBy(username(a.createdBy));
        }
        return r;
    }

    // ---------------------------------------------------------------- usage

    @Override
    public List<SplaUsageResponse> listUsage(String domainId, String productKey, String startDate, String endDate, String period, String basis) {
        Set<Long> domains = readableDomains(domainId);
        List<UsageManager.UsageRow> rows;
        if (period != null) {
            PeriodQuantities.Kind kind;
            if ("bill".equalsIgnoreCase(basis)) {
                kind = PeriodQuantities.Kind.BILL;
            } else if (basis == null || "report".equalsIgnoreCase(basis)) {
                kind = PeriodQuantities.Kind.REPORT;
            } else {
                throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "basis must be report or bill");
            }
            if (kind == PeriodQuantities.Kind.BILL && !access.isRootAdmin()) {
                throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Only a root administrator can read the billing basis");
            }
            rows = usage.period(period, kind, domains, productKey);
        } else {
            LocalDate to = endDate == null ? LocalDate.now(java.time.ZoneOffset.UTC) : date(endDate, "enddate");
            LocalDate from = startDate == null ? to.minusDays(DEFAULT_DAILY_DAYS - 1) : date(startDate, "startdate");
            rows = usage.daily(domains, productKey, from, to);
        }
        List<SplaUsageResponse> out = new ArrayList<>();
        for (UsageManager.UsageRow u : rows) {
            SplaUsageResponse r = new SplaUsageResponse();
            r.setDay(u.day);
            r.setPeriod(u.period);
            if (u.domainId != null) {
                Domain d = domainDao.findByIdIncludingRemoved(u.domainId);
                r.setDomainId(d == null ? null : d.getUuid());
                r.setDomainName(d == null ? null : d.getName());
            } else {
                r.setDomainName("Austin (all domains)");
            }
            r.setProductKey(u.productKey);
            r.setProductName(u.productName);
            r.setVersion(u.version);
            r.setBasis(u.basis);
            r.setQuantity(plain(u.quantity));
            r.setReportQty(plain(u.reportQty));
            r.setBillQty(access.isRootAdmin() ? plain(u.billQty) : null);
            r.setUnits(u.units);
            r.setExceptions(u.exceptions);
            out.add(r);
        }
        return out;
    }

    @Override
    public SplaRefreshResponse refreshUsage(String day) {
        access.requireAdmin();
        DayEvaluator.Outcome o = scheduler.refresh(day == null ? null : date(day, "day"));
        SplaRefreshResponse r = new SplaRefreshResponse();
        r.setDay(o.day.toString());
        r.setVms(o.vms);
        r.setUnits(o.units);
        r.setExceptions(o.exceptions);
        r.setGapFilled(o.gapFilled);
        history.record("usage", o.day.toString(), "SPLA.USAGE.REFRESH", "Re-evaluated " + o.day + ": " + o.vms + " VMs, " + o.units + " unit rows", access.callerUserId());
        return r;
    }

    /**
     * The domains the caller may read, or null for every domain (root admin with no filter). A named domain is checked; with no name a customer gets
     * their own tree restricted to the domains where the customer view is on.
     */
    private Set<Long> readableDomains(String domainUuid) {
        if (domainUuid != null) {
            Domain d = domainDao.findByUuid(domainUuid);
            if (d == null) {
                throw new ServerApiException(ApiErrorCode.PARAM_ERROR, "Unknown domain " + domainUuid);
            }
            access.requireRead(d.getId());
            Set<Long> one = new LinkedHashSet<>();
            one.add(d.getId());
            return one;
        }
        if (access.isRootAdmin()) {
            return null;
        }
        Set<Long> out = new LinkedHashSet<>();
        for (Long id : domainDao.getDomainAndChildrenIds(access.callerDomainId())) {
            if (access.mayRead(id)) {
                out.add(id);
            }
        }
        if (out.isEmpty()) {
            throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, "Licence usage is not enabled for your domain");
        }
        return out;
    }

    // ---------------------------------------------------------------- History

    @Override
    public List<SplaHistoryResponse> listHistory(String resourceType, String resourceId) {
        access.requireAdmin();
        List<SplaHistoryResponse> out = new ArrayList<>();
        for (Row r : LicensingDb.query("SELECT uuid, resource_type, resource_uuid, event_type, description, user_id, created FROM cloud.spla_history "
                + "WHERE resource_type = ? AND resource_uuid = ? ORDER BY created DESC, id DESC LIMIT 500", resourceType, resourceId)) {
            SplaHistoryResponse e = new SplaHistoryResponse();
            e.setId(r.str("uuid"));
            e.setResourceType(r.str("resource_type"));
            e.setResourceId(r.str("resource_uuid"));
            e.setEventType(r.str("event_type"));
            e.setDescription(r.str("description"));
            e.setUsername(username(r.lng("user_id")));
            Instant c = r.instant("created");
            e.setCreated(c == null ? null : Date.from(c));
            out.add(e);
        }
        return out;
    }

    // ---------------------------------------------------------------- helpers

    private String username(Long userId) {
        if (userId == null) {
            return null;
        }
        com.cloud.user.UserVO u = userDao.findByIdIncludingRemoved(userId);
        return u == null ? String.valueOf(userId) : u.getUsername();
    }

    private static String plain(java.math.BigDecimal b) {
        return b == null ? null : b.stripTrailingZeros().toPlainString();
    }

    private static LocalDate date(String s, String field) {
        try {
            return LocalDate.parse(s.trim());
        } catch (RuntimeException e) {
            throw new ServerApiException(ApiErrorCode.PARAM_ERROR, field + " must be a GMT day, yyyy-MM-dd");
        }
    }

    private void event(String type, String description) {
        try {
            ActionEventUtils.onCompletedActionEvent(access.callerUserId(), callerAccountId(), EventVO.LEVEL_INFO, type, description, null, null, 0);
        } catch (RuntimeException e) {
            LOG.debug("Could not record event {}: {}", type, e.getMessage());
        }
    }

    private static long callerAccountId() {
        return org.apache.cloudstack.context.CallContext.current().getCallingAccount().getId();
    }

    // ---------------------------------------------------------------- PluggableService / Configurable

    @Override
    public List<Class<?>> getCommands() {
        List<Class<?>> cmds = new ArrayList<>();
        cmds.add(ListSplaProductsCmd.class);
        cmds.add(CreateSplaProductCmd.class);
        cmds.add(UpdateSplaProductCmd.class);
        cmds.add(RetireSplaProductCmd.class);
        cmds.add(ImportSplaCatalogueCmd.class);
        cmds.add(ListSplaAssignmentsCmd.class);
        cmds.add(CreateSplaAssignmentCmd.class);
        cmds.add(EndSplaAssignmentCmd.class);
        cmds.add(ListSplaUsageCmd.class);
        cmds.add(RefreshSplaUsageCmd.class);
        cmds.add(ListSplaHistoryCmd.class);
        return cmds;
    }

    @Override
    public String getConfigComponentName() {
        return LicensingService.class.getSimpleName();
    }

    @Override
    public ConfigKey<?>[] getConfigKeys() {
        return LicensingConfig.all();
    }
}
