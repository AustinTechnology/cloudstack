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
package org.apache.cloudstack.licensing.catalogue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.cloud.utils.exception.CloudRuntimeException;

/** One version of a licence product (DESIGN 3.1). Counting rules are data: the engine has one evaluator per {@link #basis} and nothing product specific. */
public final class Product {
    public static final Set<String> FAMILIES = new HashSet<>(Arrays.asList("windows", "sql", "rds", "office", "app"));
    public static final Set<String> UNITS = new HashSet<>(Arrays.asList("core", "user", "processor", "vm"));
    public static final String VM_VCPU = "vm_vcpu";
    public static final String HOST_CORE = "host_core";
    public static final String USER_COUNT = "user_count";
    public static final String DECLARED_QTY = "declared_qty";
    public static final Set<String> BASES = new HashSet<>(Arrays.asList(VM_VCPU, HOST_CORE, USER_COUNT, DECLARED_QTY));
    public static final Set<String> PERIOD_BASES = new HashSet<>(Arrays.asList("any_day", "last_day", "peak", "average"));
    public static final Set<String> EDITIONS = new HashSet<>(Arrays.asList("std", "dc"));
    public static final String OS_CLASS_PREFIX = "os_class:";

    public long id;
    public String uuid;
    public String key;
    public int version = 1;
    public String name;
    public String family;
    public String splaPartNumber;
    public String splaDescription;
    public String unit;
    public String basis;
    public String assignScope;
    public String edition;
    public Integer minPerVm;
    public Integer minPerProcessor;
    public Integer minPerHost;
    public Integer packSize;
    public Integer osesPerSet;
    public String vmStateBasis = "allocated";
    public String dayWeighting = "none";
    public String reportBasis = "any_day";
    public String billingBasis;
    public String impliesKey;
    public boolean reportable;
    public boolean billable;
    public String meterKey;
    public int meterDivisor = 1;
    public LocalDate validFrom;
    public LocalDate validTo;
    public String state = "active";

    /** Columns whose change creates a new version; name and the two reseller texts change in place. */
    public static final List<String> COUNTING_FIELDS = Arrays.asList("family", "unit", "basis", "assignscope", "edition", "minpervm", "minperprocessor", "minperhost",
            "packsize", "osespersset", "vmstatebasis", "dayweighting", "reportbasis", "billingbasis", "implieskey", "reportable", "billable", "meterkey", "meterdivisor");
    public static final List<String> TEXT_FIELDS = Arrays.asList("name", "splapartnumber", "spladescription");

    public boolean inForceOn(LocalDate day) {
        return !day.isBefore(validFrom) && (validTo == null || day.isBefore(validTo));
    }

    /** The assign_scope tokens, in order. */
    public List<String> scopeTokens() {
        List<String> out = new ArrayList<>();
        if (assignScope != null) {
            for (String t : assignScope.split(",")) {
                if (!t.trim().isEmpty()) {
                    out.add(t.trim());
                }
            }
        }
        return out;
    }

    /** The OS class of an automatic product ({@code os_class:windows_server}), or null when the product is declared. */
    public String osClass() {
        for (String t : scopeTokens()) {
            if (t.startsWith(OS_CLASS_PREFIX)) {
                return t.substring(OS_CLASS_PREFIX.length());
            }
        }
        return null;
    }

    public boolean declarable(String scope) {
        return scopeTokens().contains(scope);
    }

    public boolean usesDirectory() {
        return scopeTokens().contains("directory");
    }

    /** Applies a map of API-style field names (lower case, no underscore) to this product. Unknown names are ignored by the caller. */
    public void apply(Map<String, String> v) {
        for (Map.Entry<String, String> e : v.entrySet()) {
            String s = e.getValue();
            switch (e.getKey()) {
                case "name": name = s; break;
                case "family": family = s; break;
                case "splapartnumber": splaPartNumber = blank(s); break;
                case "spladescription": splaDescription = blank(s); break;
                case "unit": unit = s; break;
                case "basis": basis = s; break;
                case "assignscope": assignScope = s; break;
                case "edition": edition = blank(s); break;
                case "minpervm": minPerVm = intOrNull(s); break;
                case "minperprocessor": minPerProcessor = intOrNull(s); break;
                case "minperhost": minPerHost = intOrNull(s); break;
                case "packsize": packSize = intOrNull(s); break;
                case "osespersset": osesPerSet = intOrNull(s); break;
                case "vmstatebasis": vmStateBasis = s; break;
                case "dayweighting": dayWeighting = s; break;
                case "reportbasis": reportBasis = s; break;
                case "billingbasis": billingBasis = blank(s); break;
                case "implieskey": impliesKey = blank(s); break;
                case "reportable": reportable = Boolean.parseBoolean(s); break;
                case "billable": billable = Boolean.parseBoolean(s); break;
                case "meterkey": meterKey = blank(s); break;
                case "meterdivisor": meterDivisor = s == null || s.isEmpty() ? 1 : Integer.parseInt(s); break;
                default: break;
            }
        }
    }

    private static String blank(String s) {
        return s == null || s.trim().isEmpty() ? null : s.trim();
    }

    private static Integer intOrNull(String s) {
        return s == null || s.trim().isEmpty() ? null : Integer.valueOf(s.trim());
    }

    /** Refuses a product that the engine could not evaluate. */
    public void validate() {
        if (key == null || !key.matches("[a-z0-9][a-z0-9._-]{1,62}")) {
            throw bad("key must be lower case letters, digits, dot, dash or underscore (2 to 63 characters)");
        }
        if (name == null || name.trim().isEmpty()) {
            throw bad("name is required");
        }
        require(FAMILIES, family, "family");
        require(UNITS, unit, "unit");
        require(BASES, basis, "basis");
        require(new HashSet<>(Arrays.asList("allocated", "running")), vmStateBasis, "vmstatebasis");
        require(new HashSet<>(Arrays.asList("none", "hours")), dayWeighting, "dayweighting");
        require(PERIOD_BASES, reportBasis, "reportbasis");
        if (billingBasis != null) {
            require(PERIOD_BASES, billingBasis, "billingbasis");
        }
        if (edition != null) {
            require(EDITIONS, edition, "edition");
        }
        if (assignScope == null || scopeTokens().isEmpty()) {
            throw bad("assignscope is required");
        }
        for (String t : scopeTokens()) {
            if (!(t.startsWith(OS_CLASS_PREFIX) && t.length() > OS_CLASS_PREFIX.length()) && !t.equals("vm") && !t.equals("domain") && !t.equals("directory")) {
                throw bad("assignscope token '" + t + "' is not os_class:<class>, vm, domain or directory");
            }
        }
        switch (basis) {
            case VM_VCPU:
                if (osClass() == null && !declarable("vm") && !declarable("domain")) {
                    throw bad("a vm_vcpu product needs os_class:<class>, vm or domain in assignscope");
                }
                break;
            case HOST_CORE:
                if (osClass() == null) {
                    throw bad("a host_core product needs os_class:<class> in assignscope");
                }
                if (edition == null) {
                    throw bad("a host_core product needs an edition (std or dc)");
                }
                break;
            case USER_COUNT:
                if (!usesDirectory() && !declarable("domain")) {
                    throw bad("a user_count product needs directory or domain in assignscope");
                }
                break;
            default:
                if (!declarable("vm") && !declarable("domain")) {
                    throw bad("a declared_qty product needs vm or domain in assignscope");
                }
                break;
        }
        for (Integer n : new Integer[] {minPerVm, minPerProcessor, minPerHost, packSize, osesPerSet}) {
            if (n != null && n < 1) {
                throw bad("minimums, pack size and OSEs per set must be 1 or more");
            }
        }
        if (meterDivisor < 1) {
            throw bad("meterdivisor must be 1 or more");
        }
        if (billable && (meterKey == null || billingBasis == null)) {
            throw bad("a billable product needs a meterkey and a billingbasis");
        }
        if (impliesKey != null && impliesKey.equals(key)) {
            throw bad("a product cannot imply itself");
        }
    }

    private static void require(Set<String> allowed, String v, String field) {
        if (v == null || !allowed.contains(v)) {
            throw bad(field + " must be one of " + new java.util.TreeSet<>(allowed));
        }
    }

    private static CloudRuntimeException bad(String m) {
        return new CloudRuntimeException("Invalid licence product: " + m);
    }

    /** Field values by API-style name, for responses and History descriptions. */
    public Map<String, String> asMap() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("family", family);
        m.put("unit", unit);
        m.put("basis", basis);
        m.put("assignscope", assignScope);
        m.put("edition", edition);
        m.put("minpervm", str(minPerVm));
        m.put("minperprocessor", str(minPerProcessor));
        m.put("minperhost", str(minPerHost));
        m.put("packsize", str(packSize));
        m.put("osespersset", str(osesPerSet));
        m.put("vmstatebasis", vmStateBasis);
        m.put("dayweighting", dayWeighting);
        m.put("reportbasis", reportBasis);
        m.put("billingbasis", billingBasis);
        m.put("implieskey", impliesKey);
        m.put("reportable", String.valueOf(reportable));
        m.put("billable", String.valueOf(billable));
        m.put("meterkey", meterKey);
        m.put("meterdivisor", String.valueOf(meterDivisor));
        return m;
    }

    private static String str(Integer i) {
        return i == null ? null : String.valueOf(i);
    }
}
