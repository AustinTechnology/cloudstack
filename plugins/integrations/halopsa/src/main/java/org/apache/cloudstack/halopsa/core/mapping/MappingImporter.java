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
package org.apache.cloudstack.halopsa.core.mapping;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.core.HaloDb.Row;
import org.apache.cloudstack.halopsa.spi.MappingRow;
import org.apache.cloudstack.halopsa.spi.MappingRow.Scope;
import org.apache.cloudstack.halopsa.spi.ServiceClass;
import org.apache.commons.lang3.StringUtils;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.InvalidParameterValueException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Imports mapping rows taken from {@code CUSTOMER-MAPPING.md} (see {@code tools/mapping_md_to_json.py}). Dry-run first: the report has one
 * outcome per input row, and {@code apply} creates only the rows reported {@code create}.
 *
 * <p>Input: a JSON array of objects with {@code scope} ({@code domain} or {@code resource}), {@code domain_uuid} or {@code domain_path}
 * (domain rows), {@code resource_type} + {@code resource_name} + {@code resource_domain_path} (resource rows), {@code halo_client_id}
 * ({@code null} or missing = no client), {@code halo_client_name}, {@code service_class}, {@code billable}, {@code status}, {@code valid_from}
 * ({@code yyyy-MM-dd}, taken as 00:00 AWST) and {@code note}.</p>
 */
public class MappingImporter {
    public static final String CREATE = "create";
    public static final String SKIP_IDENTICAL = "skip-identical";
    public static final String CONFLICT = "conflict";
    public static final String SKIP_NO_CLIENT = "skip-no-client";
    public static final String SKIP_NOT_CONFIRMED = "skip-not-confirmed";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static class Outcome {
        public int index;
        public String subject;
        public String outcome;
        public String detail;
        public MappingRow row;
    }

    private final MappingServiceImpl mappings;
    private final DomainDao domainDao;

    public MappingImporter(MappingServiceImpl mappings, DomainDao domainDao) {
        this.mappings = mappings;
        this.domainDao = domainDao;
    }

    /** Evaluates every row; never writes. */
    public List<Outcome> plan(String json) {
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (IOException e) {
            throw new InvalidParameterValueException("The rows are not valid JSON: " + e.getMessage());
        }
        if (root == null || !root.isArray()) {
            throw new InvalidParameterValueException("The rows must be a JSON array");
        }
        List<Outcome> out = new ArrayList<>();
        List<MappingRow> planned = new ArrayList<>();
        int i = 0;
        for (JsonNode n : root) {
            Outcome o = new Outcome();
            o.index = i++;
            o.subject = StringUtils.defaultString(text(n, "domain_path"), StringUtils.defaultString(text(n, "domain_uuid"), text(n, "resource_name")));
            evaluate(n, o, planned);
            out.add(o);
        }
        return out;
    }

    private void evaluate(JsonNode n, Outcome o, List<MappingRow> planned) {
        Long client = n.hasNonNull("halo_client_id") && n.get("halo_client_id").asLong() > 0 ? n.get("halo_client_id").asLong() : null;
        if (client == null) {
            o.outcome = SKIP_NO_CLIENT;
            o.detail = "no Halo client: no mapping row is created";
            return;
        }
        String status = StringUtils.defaultString(text(n, "status")).toLowerCase();
        if (!status.startsWith("confirmed")) {
            o.outcome = SKIP_NOT_CONFIRMED;
            o.detail = "status '" + status + "' (only confirmed rows are imported)";
            return;
        }
        MappingRow row = new MappingRow().setHaloClientId(client).setHaloClientName(text(n, "halo_client_name")).setNote(text(n, "note"));
        try {
            row.setServiceClass(ServiceClass.fromDb(StringUtils.defaultIfBlank(text(n, "service_class"), "customer")));
            row.setBillable(!n.has("billable") || n.get("billable").asBoolean(true));
            row.setValidFrom(startOfDayAwst(LocalDate.parse(StringUtils.defaultIfBlank(text(n, "valid_from"), "2026-11-29"))));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            o.outcome = CONFLICT;
            o.detail = "bad value: " + e.getMessage();
            return;
        }
        String scope = StringUtils.defaultString(text(n, "scope"), "domain").toLowerCase();
        if ("domain".equals(scope)) {
            DomainVO d = StringUtils.isNotBlank(text(n, "domain_uuid")) ? domainDao.findByUuid(text(n, "domain_uuid")) : domainDao.findDomainByPath(pathOf(text(n, "domain_path")));
            if (d == null) {
                o.outcome = CONFLICT;
                o.detail = "domain not found";
                return;
            }
            row.setScope(Scope.DOMAIN).setDomainId(d.getId()).setDomainUuid(d.getUuid());
        } else if ("resource".equals(scope)) {
            String type = StringUtils.defaultIfBlank(text(n, "resource_type"), "VirtualMachine");
            if (!"VirtualMachine".equals(type)) {
                o.outcome = CONFLICT;
                o.detail = "unsupported resource type " + type;
                return;
            }
            DomainVO d = domainDao.findDomainByPath(pathOf(StringUtils.defaultIfBlank(text(n, "resource_domain_path"), "ROOT")));
            if (d == null) {
                o.outcome = CONFLICT;
                o.detail = "resource domain not found";
                return;
            }
            List<Row> vms = HaloDb.query("SELECT v.uuid FROM cloud.vm_instance v JOIN cloud.user_vm u ON u.id = v.id WHERE v.removed IS NULL AND v.type = 'User' AND v.domain_id = ? "
                    + "AND (u.display_name = ? OR v.instance_name = ? OR v.name = ?)", d.getId(), text(n, "resource_name"), text(n, "resource_name"), text(n, "resource_name"));
            if (vms.size() != 1) {
                o.outcome = CONFLICT;
                o.detail = vms.isEmpty() ? "VM '" + text(n, "resource_name") + "' not found in " + d.getPath() : "VM name is ambiguous (" + vms.size() + " matches)";
                return;
            }
            row.setScope(Scope.RESOURCE).setResourceType(type).setResourceUuid(vms.get(0).str("uuid")).setDomainId(d.getId());
        } else {
            o.outcome = CONFLICT;
            o.detail = "unsupported scope " + scope;
            return;
        }
        o.row = row;
        // identical to an existing open row, or clashing with one
        List<MappingRow> existing = new ArrayList<>(mappings.allRows());
        existing.addAll(planned);
        for (MappingRow r : existing) {
            if (!r.isVoided() && MappingResolver.sameSubject(r, row) && MappingResolver.overlaps(r, row)) {
                boolean same = r.getHaloClientId() == row.getHaloClientId() && r.getServiceClass() == row.getServiceClass() && r.isBillable() == row.isBillable();
                o.outcome = same ? SKIP_IDENTICAL : CONFLICT;
                o.detail = same ? "already mapped the same way" : "overlaps a row for Halo client " + r.getHaloClientId() + " (" + r.getServiceClass().db() + ")";
                return;
            }
        }
        planned.add(row);
        o.outcome = CREATE;
        o.detail = row.getScope().name().toLowerCase() + " -> Halo client " + client + " (" + row.getServiceClass().db() + ", billable=" + (row.isBillable() ? 1 : 0) + ")";
    }

    /** Creates the rows reported {@code create}; returns the same list with details updated. */
    public List<Outcome> apply(List<Outcome> plan, Long userId) {
        for (Outcome o : plan) {
            if (CREATE.equals(o.outcome)) {
                try {
                    mappings.create(o.row, userId);
                    o.detail = "created " + o.row.getUuid();
                } catch (InvalidParameterValueException e) {
                    o.outcome = CONFLICT;
                    o.detail = e.getMessage();
                }
            }
        }
        return plan;
    }

    private static String text(JsonNode n, String f) {
        return n.hasNonNull(f) ? n.get(f).asText() : null;
    }

    /** CUSTOMER-MAPPING.md writes paths as {@code ROOT/Name}; CloudStack stores {@code /Name/}, with ROOT as {@code /}. */
    public static String pathOf(String p) {
        if (p == null || p.isEmpty() || "ROOT".equals(p) || "/".equals(p)) {
            return "/";
        }
        String s = p.startsWith("ROOT/") ? p.substring(5) : (p.startsWith("/") ? p.substring(1) : p);
        if (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return "/" + s + "/";
    }

    /** A date-only mapping start means 00:00 AWST (Perth), so a row dated today is already in force for the operator who imports it. */
    static Instant startOfDayAwst(LocalDate d) {
        return d.atStartOfDay(ZoneId.of("Australia/Perth")).toInstant();
    }

    /** Parses a mapping start date for create/end (date or ISO instant). */
    public static Instant parseInstant(String s) {
        try {
            if (s.length() <= 10) {
                return startOfDayAwst(LocalDate.parse(s));
            }
            return Instant.parse(s);
        } catch (DateTimeParseException e) {
            throw new InvalidParameterValueException("Cannot read the date '" + s + "' (use yyyy-MM-dd or an ISO instant such as 2026-11-29T00:00:00Z)");
        }
    }
}
