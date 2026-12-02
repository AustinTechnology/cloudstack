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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.cloudstack.licensing.catalogue.Product;
import org.apache.cloudstack.licensing.engine.PeriodQuantities;

/**
 * Turns the period quantities of {@code UsageManager.periodResults(period, REPORT, ...)} into report lines (DESIGN 8.1). Pure: the database, the Halo
 * mapping and the clock are behind the inputs, so the rules can be tested with plain objects. It never aggregates days itself; every quantity it
 * prints is a {@link PeriodQuantities} result, plus the signed adjustments of the period.
 */
public final class ReportBuilder {
    public static final String TOTAL = "total";
    public static final String CUSTOMER = "customer";
    public static final String INTERNAL = "internal";
    public static final String HOST = "austin_host";
    public static final String EXEMPT = "exempt";
    public static final String ADJUSTMENT = "adjustment";

    /** The part of a {@code PeriodQuantities.Result} the report prints. */
    public static final class Qty {
        public final BigDecimal quantity;
        public final int units;
        public final Set<String> codes;
        public final int daysNoCount;

        public Qty(BigDecimal quantity, int units, Set<String> codes, int daysNoCount) {
            this.quantity = quantity;
            this.units = units;
            this.codes = codes;
            this.daysNoCount = daysNoCount;
        }
    }

    /** One product's period quantities per domain id, {@link PeriodQuantities#AUSTIN} being the Austin-level total. */
    public static final class ProductQty {
        public final Product product;
        public final Map<Long, Qty> byDomain;

        public ProductQty(Product product, Map<Long, Qty> byDomain) {
            this.product = product;
            this.byDomain = byDomain;
        }
    }

    /** A domain as the report shows it. {@code clientId} is null when no Halo client is mapped; {@code serviceClass} is the Halo class or null. */
    public static final class DomainRef {
        public long id;
        public String name;
        public Long clientId;
        public String clientName;
        public String serviceClass;
        public boolean root;

        public DomainRef(long id, String name) {
            this.id = id;
            this.name = name;
        }

        boolean internal() {
            return root || "internal".equals(serviceClass) || "managed-service".equals(serviceClass);
        }
    }

    public interface Directory {
        DomainRef domain(long id);
    }

    public static final class Exemption {
        public String productKey;
        public String scope;
        public String subject;
        public String reason;
        public boolean report;
        public boolean bill;
        public String agreementRef;
        public LocalDate saEndDate;
        public String note;
        public LocalDate validFrom;
        public LocalDate validTo;
    }

    public static final class Adjustment {
        public String productKey;
        public Long domainId;
        public BigDecimal quantity;
        public String adjustsPeriod;
        public String reason;
    }

    public static final class Line {
        public String section;
        public String productKey;
        public int productVersion;
        public String productName;
        public String partNumber;
        public String unit;
        public Long haloClientId;
        public String clientName;
        public String domainIds;
        public BigDecimal quantity = BigDecimal.ZERO;
        public int vmCount;
        public String basisNote;
        public String adjustsPeriod;
        public String detail;
    }

    /** An exception the report lists: a code the evaluator raised on the units behind a quantity, or a day that was not clean. */
    public static final class Note {
        public String productKey;
        public String subject;
        public String code;
        public String detail;

        public Note(String productKey, String subject, String code, String detail) {
            this.productKey = productKey;
            this.subject = subject;
            this.code = code;
            this.detail = detail;
        }
    }

    public static final class Result {
        public final List<Line> lines = new ArrayList<>();
        public final List<Note> exceptions = new ArrayList<>();
        /** Catalogue version of every product the report uses; these versions are frozen once the report is final. */
        public final Map<String, Integer> versions = new TreeMap<>();
    }

    private ReportBuilder() {
    }

    /**
     * @param catalogue the version of every product key in force at the period's end (used for adjustments of a product that has no usage)
     * @param dayNotes  exceptions about whole days (not closed, gap filled), added as they are
     */
    public static Result build(List<ProductQty> products, Map<String, Product> catalogue, Directory dir, List<Adjustment> adjustments, List<Exemption> exemptions,
            List<Note> dayNotes) {
        Result out = new Result();
        Map<String, BigDecimal> adjSum = new TreeMap<>();
        for (Adjustment a : adjustments) {
            adjSum.merge(a.productKey, a.quantity, BigDecimal::add);
        }
        List<ProductQty> sorted = new ArrayList<>(products);
        sorted.sort(Comparator.comparing(pq -> pq.product.key));
        Set<String> totalled = new TreeSet<>();
        for (ProductQty pq : sorted) {
            Product p = pq.product;
            boolean host = Product.HOST_CORE.equals(p.basis);
            if (!p.reportable && !host) {
                continue;
            }
            out.versions.put(p.key, p.version);
            Qty austin = pq.byDomain.get(PeriodQuantities.AUSTIN);
            BigDecimal austinQty = austin == null ? BigDecimal.ZERO : austin.quantity;
            List<Line> body = new ArrayList<>();
            if (host) {
                Line l = line(HOST, p);
                l.clientName = "Austin (host cores)";
                l.quantity = austinQty;
                l.vmCount = austin == null ? 0 : austin.units;
                l.basisNote = p.reportable ? p.reportBasis + " basis, in the total" : "information only, not in the total";
                body.add(l);
                notes(out, p, "Austin hosts", austin);
            } else {
                body.addAll(domainLines(out, p, pq, dir));
            }
            if (p.reportable) {
                BigDecimal adj = adjSum.getOrDefault(p.key, BigDecimal.ZERO);
                Line t = line(TOTAL, p);
                t.clientName = "Austin (all customers)";
                t.quantity = austinQty.add(adj);
                t.vmCount = austin == null ? 0 : austin.units;
                BigDecimal lines = BigDecimal.ZERO;
                for (Line l : body) {
                    lines = lines.add(l.quantity);
                }
                StringBuilder note = new StringBuilder(p.reportBasis + " basis");
                if (lines.compareTo(austinQty) != 0 && !host) {
                    note.append("; customer and internal lines add up to ").append(plain(lines)).append(" (a unit that moved domain counts once in the total)");
                }
                if (adj.signum() != 0) {
                    note.append("; includes adjustments ").append(signed(adj));
                }
                t.basisNote = note.toString();
                out.lines.add(t);
                totalled.add(p.key);
            }
            out.lines.addAll(body);
        }
        for (Map.Entry<String, BigDecimal> e : adjSum.entrySet()) {
            Product p = catalogue.get(e.getKey());
            if (p == null || totalled.contains(e.getKey())) {
                continue;
            }
            out.versions.put(p.key, p.version);
            Line t = line(TOTAL, p);
            t.clientName = "Austin (all customers)";
            t.quantity = e.getValue();
            t.basisNote = "no usage in the period; adjustments " + signed(e.getValue());
            out.lines.add(0, t);
        }
        for (Adjustment a : adjustments) {
            Product p = catalogue.get(a.productKey);
            if (p == null) {
                continue;
            }
            out.versions.put(p.key, p.version);
            Line l = line(ADJUSTMENT, p);
            if (a.domainId != null) {
                DomainRef d = dir.domain(a.domainId);
                l.haloClientId = d.clientId;
                l.clientName = d.clientName != null ? d.clientName : d.name;
                l.domainIds = String.valueOf(d.id);
            } else {
                l.clientName = "Austin";
            }
            l.quantity = a.quantity;
            l.adjustsPeriod = a.adjustsPeriod;
            l.basisNote = a.reason;
            out.lines.add(l);
        }
        for (Exemption x : exemptions) {
            Product p = catalogue.get(x.productKey);
            Line l = new Line();
            l.section = EXEMPT;
            l.productKey = x.productKey;
            l.productVersion = p == null ? 0 : p.version;
            l.productName = p == null ? null : p.name;
            l.partNumber = p == null ? null : p.splaPartNumber;
            l.unit = p == null ? null : p.unit;
            l.clientName = x.subject;
            l.basisNote = x.reason + (x.report ? " (still reported)" : " (not reported)") + (x.bill ? ", billed" : ", not billed");
            l.detail = evidence(x);
            out.lines.add(l);
        }
        out.exceptions.addAll(dayNotes);
        return out;
    }

    private static List<Line> domainLines(Result out, Product p, ProductQty pq, Directory dir) {
        Map<String, Line> groups = new LinkedHashMap<>();
        for (Map.Entry<Long, Qty> e : pq.byDomain.entrySet()) {
            if (e.getKey() == PeriodQuantities.AUSTIN) {
                continue;
            }
            DomainRef d = dir.domain(e.getKey());
            String section = d.internal() ? INTERNAL : CUSTOMER;
            String key = section + (d.clientId != null ? "|c" + d.clientId : "|d" + d.id);
            Line l = groups.get(key);
            if (l == null) {
                l = line(section, p);
                l.haloClientId = d.clientId;
                l.clientName = d.clientName != null ? d.clientName : d.name;
                l.domainIds = String.valueOf(d.id);
                l.basisNote = p.reportBasis + " basis" + (d.clientId == null && !d.root ? "; no Halo client mapped, shown by domain" : "")
                        + (d.root ? "; ROOT domain (Austin's own)" : "") + (!d.root && d.serviceClass != null && !"customer".equals(d.serviceClass) ? "; Halo class " + d.serviceClass : "");
                groups.put(key, l);
            } else {
                l.domainIds = l.domainIds + "," + d.id;
            }
            l.quantity = l.quantity.add(e.getValue().quantity);
            l.vmCount += e.getValue().units;
            notes(out, p, d.name, e.getValue());
        }
        List<Line> lines = new ArrayList<>(groups.values());
        lines.sort(Comparator.comparing((Line l) -> l.section).thenComparing(l -> l.clientName == null ? "" : l.clientName.toLowerCase()));
        return lines;
    }

    private static void notes(Result out, Product p, String subject, Qty q) {
        if (q == null) {
            return;
        }
        for (String c : q.codes) {
            out.exceptions.add(new Note(p.key, subject, c, null));
        }
        if (q.daysNoCount > 0) {
            out.exceptions.add(new Note(p.key, subject, "no_count_days", q.daysNoCount + " day(s) had no count and no override"));
        }
    }

    private static Line line(String section, Product p) {
        Line l = new Line();
        l.section = section;
        l.productKey = p.key;
        l.productVersion = p.version;
        l.productName = p.name;
        l.partNumber = p.splaPartNumber;
        l.unit = p.unit;
        return l;
    }

    private static String evidence(Exemption x) {
        StringBuilder b = new StringBuilder();
        b.append(x.scope).append(" scope, from ").append(x.validFrom);
        if (x.validTo != null) {
            b.append(" to ").append(x.validTo);
        }
        if (x.agreementRef != null && !x.agreementRef.isEmpty()) {
            b.append("; agreement ").append(x.agreementRef);
        }
        if (x.saEndDate != null) {
            b.append("; SA ends ").append(x.saEndDate);
        }
        if (x.note != null && !x.note.isEmpty()) {
            b.append("; ").append(x.note);
        }
        return b.toString();
    }

    public static String plain(BigDecimal b) {
        return b == null ? "" : (b.signum() == 0 ? "0" : b.stripTrailingZeros().toPlainString());
    }

    private static String signed(BigDecimal b) {
        return (b.signum() > 0 ? "+" : "") + plain(b);
    }
}
