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
package org.apache.cloudstack.licensing.assign;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.catalogue.ProductStore;
import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.core.LicensingDb;
import org.apache.cloudstack.licensing.core.LicensingDb.Row;

import com.cloud.domain.Domain;
import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.vm.VMInstanceVO;
import com.cloud.vm.VirtualMachine;
import com.cloud.vm.dao.VMInstanceDao;

/** Declarations, exemptions and overrides (DESIGN 5). Dates are GMT days, {@code valid_to} is the first day the row no longer applies. */
public class AssignmentManager {
    static final String COLS = "id, uuid, product_key, scope, vm_id, domain_id, quantity, report, bill, reason, agreement_ref, sa_end_date, note, valid_from, valid_to, "
            + "created, created_by, ended_by, removed";
    private static final LocalDate FOREVER = LocalDate.of(9999, 12, 31);

    @Inject
    private ProductStore products;
    @Inject
    private HistoryService history;
    @Inject
    private FrozenGuard guard;
    @Inject
    private VMInstanceDao vmDao;
    @Inject
    private DomainDao domainDao;

    static Assignment map(Row r) {
        Assignment a = new Assignment();
        a.id = r.lng("id", 0);
        a.uuid = r.str("uuid");
        a.productKey = r.str("product_key");
        a.scope = r.str("scope");
        a.vmId = r.lng("vm_id");
        a.domainId = r.lng("domain_id", 0);
        a.quantity = r.dec("quantity");
        a.report = r.bool("report");
        a.bill = r.bool("bill");
        a.reason = r.str("reason");
        a.agreementRef = r.str("agreement_ref");
        a.saEndDate = r.date("sa_end_date");
        a.note = r.str("note");
        a.validFrom = r.date("valid_from");
        a.validTo = r.date("valid_to");
        a.created = r.instant("created");
        a.createdBy = r.lng("created_by");
        a.endedBy = r.lng("ended_by");
        a.removed = r.instant("removed");
        return a;
    }

    /** Filter for {@link #list}; null fields do not filter. */
    public static final class Filter {
        public String productKey;
        public Collection<Long> domainIds;
        public String reason;
        public Long vmId;
        public LocalDate activeOn;
        public boolean includeEnded;
    }

    public List<Assignment> list(Filter f) {
        StringBuilder sql = new StringBuilder("SELECT " + COLS + " FROM cloud.spla_assignment WHERE removed IS NULL");
        List<Object> p = new ArrayList<>();
        if (f.productKey != null) {
            sql.append(" AND product_key = ?");
            p.add(f.productKey);
        }
        if (f.reason != null) {
            sql.append(" AND reason = ?");
            p.add(f.reason);
        }
        if (f.vmId != null) {
            sql.append(" AND vm_id = ?");
            p.add(f.vmId);
        }
        if (f.domainIds != null) {
            if (f.domainIds.isEmpty()) {
                return new ArrayList<>();
            }
            sql.append(" AND domain_id IN (");
            boolean first = true;
            for (Long d : f.domainIds) {
                sql.append(first ? "?" : ",?");
                first = false;
                p.add(d);
            }
            sql.append(")");
        }
        if (f.activeOn != null) {
            sql.append(" AND valid_from <= ? AND (valid_to IS NULL OR valid_to > ?)");
            p.add(f.activeOn);
            p.add(f.activeOn);
        } else if (!f.includeEnded) {
            sql.append(" AND (valid_to IS NULL OR valid_to > ?)");
            p.add(guard.today());
        }
        sql.append(" ORDER BY product_key, valid_from, id");
        List<Assignment> out = new ArrayList<>();
        for (Row r : LicensingDb.query(sql.toString(), p.toArray())) {
            out.add(map(r));
        }
        return out;
    }

    public Assignment findByUuid(String uuid) {
        Row r = LicensingDb.queryOne("SELECT " + COLS + " FROM cloud.spla_assignment WHERE uuid = ? AND removed IS NULL", uuid);
        return r == null ? null : map(r);
    }

    /** Rows applying on the day, for the evaluator. */
    public List<Assignment> inForce(LocalDate day) {
        List<Assignment> out = new ArrayList<>();
        for (Row r : LicensingDb.query("SELECT " + COLS + " FROM cloud.spla_assignment WHERE removed IS NULL AND valid_from <= ? AND (valid_to IS NULL OR valid_to > ?)", day, day)) {
            Assignment a = map(r);
            if (a.inForceOn(day)) {
                out.add(a);
            }
        }
        return out;
    }

    /**
     * Creates an assignment from API-style fields: productkey, scope (vm|domain), vmid (uuid), domainid (uuid), quantity, report, bill, reason, agreementref,
     * saenddate, note, validfrom (yyyy-MM-dd). Refuses what the engine could not apply.
     */
    public Assignment create(Map<String, String> v, Long userId) {
        Assignment a = new Assignment();
        a.productKey = v.get("productkey");
        a.scope = v.get("scope");
        a.reason = v.get("reason") == null ? Assignment.DECLARED : v.get("reason");
        a.agreementRef = v.get("agreementref");
        a.note = v.get("note");
        a.saEndDate = v.get("saenddate") == null ? null : parseDate(v.get("saenddate"), "saenddate");
        a.validFrom = v.get("validfrom") == null ? guard.today() : parseDate(v.get("validfrom"), "validfrom");
        a.validTo = v.get("validto") == null ? null : parseDate(v.get("validto"), "validto");
        a.quantity = v.get("quantity") == null ? null : new BigDecimal(v.get("quantity"));
        if ("vm".equals(a.scope)) {
            VMInstanceVO vm = vmDao.findByUuid(v.get("vmid"));
            if (vm == null || vm.getType() != VirtualMachine.Type.User) {
                throw refuse("Unknown VM " + v.get("vmid"));
            }
            a.vmId = vm.getId();
            a.domainId = vm.getDomainId();
        } else if ("domain".equals(a.scope)) {
            Domain d = domainDao.findByUuid(v.get("domainid"));
            if (d == null) {
                throw refuse("Unknown domain " + v.get("domainid"));
            }
            a.domainId = d.getId();
        } else {
            throw refuse("scope must be vm or domain");
        }
        applyFlags(a, v);
        return save(a, userId);
    }

    static void applyFlags(Assignment a, Map<String, String> v) {
        if (!Assignment.REASONS.contains(a.reason)) {
            throw refuse("reason must be one of " + new java.util.TreeSet<>(Assignment.REASONS));
        }
        boolean report = true;
        boolean bill = true;
        switch (a.reason) {
            case "byol_lm":
            case "byol_fvb":
            case "internal":
            case "eval":
                report = false;
                bill = false;
                break;
            case "bundled":
                bill = false;
                break;
            case "other":
                if (v.get("report") == null || v.get("bill") == null) {
                    throw refuse("reason other needs report and bill stated");
                }
                break;
            default:
                break;
        }
        if (v.get("report") != null) {
            report = Boolean.parseBoolean(v.get("report"));
        }
        if (v.get("bill") != null) {
            bill = Boolean.parseBoolean(v.get("bill"));
        }
        a.report = report;
        a.bill = bill;
    }

    Assignment save(Assignment a, Long userId) {
        Product p = products.latest(a.productKey);
        if (p == null) {
            throw refuse("Unknown licence product " + a.productKey);
        }
        validate(a, p);
        if (a.validTo != null && !a.validTo.isAfter(a.validFrom)) {
            throw refuse("validto must be after validfrom");
        }
        guard.requireOpen(a.validFrom, a.validTo == null ? null : a.validTo.minusDays(1), "This assignment");
        Row clash = LicensingDb.queryOne("SELECT uuid FROM cloud.spla_assignment WHERE removed IS NULL AND product_key = ? AND scope = ? AND domain_id = ? AND IFNULL(vm_id, 0) = ? "
                + "AND (reason = 'declared') = ? AND valid_from < ? AND (valid_to IS NULL OR valid_to > ?) LIMIT 1",
                a.productKey, a.scope, a.domainId, a.vmId == null ? 0L : a.vmId, a.declaration(), a.validTo == null ? FOREVER : a.validTo, a.validFrom);
        if (clash != null) {
            throw refuse("An overlapping " + (a.declaration() ? "declaration" : "exemption") + " exists (" + clash.str("uuid") + "); end it first");
        }
        a.uuid = UUID.randomUUID().toString();
        a.created = Instant.now();
        a.createdBy = userId;
        a.id = LicensingDb.insert("INSERT INTO cloud.spla_assignment (uuid, product_key, scope, vm_id, domain_id, quantity, report, bill, reason, agreement_ref, sa_end_date, note, "
                + "valid_from, valid_to, created, created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                a.uuid, a.productKey, a.scope, a.vmId, a.domainId, a.quantity, a.report, a.bill, a.reason, a.agreementRef, a.saEndDate, a.note, a.validFrom, a.validTo,
                a.created, a.createdBy);
        history.record("assignment", a.uuid, "SPLA.ASSIGNMENT.CREATE", describe(a), userId);
        return a;
    }

    static void validate(Assignment a, Product p) {
        boolean vm = "vm".equals(a.scope);
        if (a.declaration()) {
            if (!a.report || !a.bill) {
                throw refuse("A declaration counts and bills; use an exemption reason to change that");
            }
            switch (p.basis) {
                case Product.VM_VCPU:
                    if (vm && !p.declarable("vm")) {
                        throw refuse(p.key + " cannot be declared per VM");
                    }
                    if (!vm && !p.declarable("domain")) {
                        throw refuse(p.key + " cannot be declared per domain");
                    }
                    if (vm && a.quantity != null) {
                        throw refuse("A per-VM core declaration takes its cores from the VM; leave quantity empty");
                    }
                    if (!vm) {
                        needQuantity(a, "A domain-wide core declaration");
                    }
                    break;
                case Product.USER_COUNT:
                    if (vm) {
                        throw refuse("A directory-count override is per domain");
                    }
                    needQuantity(a, "A directory-count override");
                    if (a.note == null || a.note.trim().isEmpty()) {
                        throw refuse("A directory-count override needs a note");
                    }
                    break;
                case Product.DECLARED_QTY:
                    if (!p.declarable(vm ? "vm" : "domain")) {
                        throw refuse(p.key + " cannot be declared per " + (vm ? "VM" : "domain"));
                    }
                    needQuantity(a, "A declared quantity");
                    break;
                default:
                    throw refuse(p.key + " is counted from host profiles and cannot be declared");
            }
        } else {
            a.quantity = null;
            if ("other".equals(a.reason) && (a.note == null || a.note.trim().isEmpty())) {
                throw refuse("reason other needs a note");
            }
        }
    }

    private static void needQuantity(Assignment a, String what) {
        if (a.quantity == null || a.quantity.signum() <= 0) {
            throw refuse(what + " needs a quantity above 0");
        }
    }

    /** Ends a row from {@code validTo} (default tomorrow). A row that has not started is withdrawn instead. */
    public Assignment end(String uuid, LocalDate validTo, Long userId) {
        Assignment a = findByUuid(uuid);
        if (a == null) {
            throw refuse("Unknown assignment " + uuid);
        }
        LocalDate today = guard.today();
        if (a.validFrom.isAfter(today)) {
            LicensingDb.update("UPDATE cloud.spla_assignment SET removed = ?, ended_by = ? WHERE id = ?", Instant.now(), userId, a.id);
            history.record("assignment", a.uuid, "SPLA.ASSIGNMENT.WITHDRAW", "Withdrew before it started: " + describe(a), userId);
            a.removed = Instant.now();
            return a;
        }
        LocalDate to = validTo == null ? today.plusDays(1) : validTo;
        if (!to.isAfter(a.validFrom)) {
            throw refuse("The end day must be after the start day " + a.validFrom);
        }
        if (a.validTo != null && !a.validTo.isAfter(to)) {
            throw refuse("The assignment already ends " + a.validTo);
        }
        guard.requireOpen(to, a.validTo == null ? null : a.validTo.minusDays(1), "Ending this assignment");
        LicensingDb.update("UPDATE cloud.spla_assignment SET valid_to = ?, ended_by = ? WHERE id = ?", to, userId, a.id);
        a.validTo = to;
        a.endedBy = userId;
        history.record("assignment", a.uuid, "SPLA.ASSIGNMENT.END", "Ended from " + to + ": " + describe(a), userId);
        return a;
    }

    /** Seed exemptions: {@code domain} is a name and only ROOT is resolved. Returns skipped, would create or created. */
    public String importExemption(Map<String, String> v, boolean dryRun, Long userId) {
        if (!"ROOT".equals(v.get("domain"))) {
            throw refuse("The seed can only exempt the ROOT domain, not " + v.get("domain"));
        }
        DomainVO root = domainDao.findById(Domain.ROOT_DOMAIN);
        if (root == null) {
            throw refuse("The ROOT domain was not found");
        }
        Assignment a = new Assignment();
        a.productKey = v.get("productkey");
        a.scope = v.get("scope");
        a.domainId = root.getId();
        a.reason = v.get("reason");
        a.note = v.get("note");
        a.validFrom = guard.today();
        applyFlags(a, v);
        Row exists = LicensingDb.queryOne("SELECT uuid FROM cloud.spla_assignment WHERE removed IS NULL AND product_key = ? AND scope = ? AND domain_id = ? AND reason = ? "
                + "AND (valid_to IS NULL OR valid_to > ?) LIMIT 1", a.productKey, a.scope, a.domainId, a.reason, guard.today());
        if (exists != null) {
            return "skipped";
        }
        if (dryRun) {
            validate(a, mustFind(a.productKey));
            return "would create";
        }
        save(a, userId);
        return "created";
    }

    private Product mustFind(String key) {
        Product p = products.latest(key);
        if (p == null) {
            throw refuse("Unknown licence product " + key + " (import the products first)");
        }
        return p;
    }

    public static String describe(Assignment a) {
        return a.reason + " " + a.productKey + " " + a.scope + (a.vmId != null ? " vm#" + a.vmId : "") + " domain#" + a.domainId
                + (a.quantity != null ? " qty " + a.quantity.stripTrailingZeros().toPlainString() : "") + " from " + a.validFrom + (a.validTo != null ? " to " + a.validTo : "")
                + " report=" + a.report + " bill=" + a.bill;
    }

    private static LocalDate parseDate(String s, String field) {
        try {
            return LocalDate.parse(s.trim());
        } catch (RuntimeException e) {
            throw refuse(field + " must be a GMT day, yyyy-MM-dd");
        }
    }

    private static ServerApiException refuse(String m) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, m);
    }
}
