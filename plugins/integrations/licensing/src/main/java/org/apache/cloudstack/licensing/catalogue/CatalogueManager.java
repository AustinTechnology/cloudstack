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

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.licensing.assign.AssignmentManager;
import org.apache.cloudstack.licensing.assign.FrozenGuard;
import org.apache.cloudstack.licensing.core.HistoryService;
import org.apache.cloudstack.licensing.spi.LicensingProviders;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The licence catalogue (DESIGN 3). Versioning rule: changing the name or the reseller texts rewrites the row; changing any counting column ends version n at
 * the new version's {@code valid_from} (a future GMT day) and creates version n+1. A version used by a final report or an applied bill is never edited, only ended.
 */
public class CatalogueManager {
    public static final String SEED_RESOURCE = "/org/apache/cloudstack/licensing/licensing-catalogue-seed.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Inject
    private ProductStore store;
    @Inject
    private HistoryService history;
    @Inject
    private LicensingProviders providers;
    @Inject
    private FrozenGuard guard;
    @Inject
    private AssignmentManager assignments;

    /** One line of an import result. */
    public static final class SeedResult {
        public final String kind;
        public final String key;
        public final String action;
        public final String detail;

        SeedResult(String kind, String key, String action, String detail) {
            this.kind = kind;
            this.key = key;
            this.action = action;
            this.detail = detail;
        }
    }

    public List<Product> list(String key, String family, LocalDate inForceOn, boolean includeEnded) {
        List<Product> out = new ArrayList<>();
        LocalDate today = guard.today();
        for (Product p : store.all()) {
            if (key != null && !key.equals(p.key)) {
                continue;
            }
            if (family != null && !family.equals(p.family)) {
                continue;
            }
            if (inForceOn != null && !p.inForceOn(inForceOn)) {
                continue;
            }
            if (!includeEnded && inForceOn == null && p.validTo != null && !p.validTo.isAfter(today)) {
                continue;
            }
            out.add(p);
        }
        return out;
    }

    public Product findByUuid(String uuid) {
        return store.findByUuid(uuid);
    }

    public List<Product> inForce(LocalDate day) {
        return store.inForce(day);
    }

    public Product create(Map<String, String> spec, String key, LocalDate validFrom, Long userId) {
        if (store.latest(key) != null) {
            throw refuse("Product " + key + " already exists; use updateSplaProduct to change it");
        }
        Product p = new Product();
        p.key = key;
        p.apply(spec);
        p.validFrom = validFrom == null ? guard.today() : validFrom;
        validate(p);
        store.insert(p, userId);
        history.record("product", p.uuid, "SPLA.PRODUCT.CREATE", "Created " + p.key + " v1 from " + p.validFrom, userId);
        return p;
    }

    /** In place for texts (or for a version that has not started), otherwise a new version from {@code validFrom} (default tomorrow). */
    public Product update(String uuid, Map<String, String> changes, LocalDate validFrom, Long userId) {
        Product cur = store.findByUuid(uuid);
        if (cur == null) {
            throw refuse("Unknown licence product " + uuid);
        }
        Product latest = store.latest(cur.key);
        if (latest.id != cur.id) {
            throw refuse("Only the latest version of " + cur.key + " (v" + latest.version + ") can be changed");
        }
        if (providers.productVersionFrozen(cur.key, cur.version)) {
            throw refuse(cur.key + " v" + cur.version + " is used by a final report or an applied bill and cannot be edited; end it and add a new version");
        }
        boolean counting = false;
        for (String f : changes.keySet()) {
            if (Product.COUNTING_FIELDS.contains(f)) {
                counting = true;
            } else if (!Product.TEXT_FIELDS.contains(f)) {
                throw refuse("Unknown product field " + f);
            }
        }
        LocalDate today = guard.today();
        if (!counting || cur.validFrom.isAfter(today)) {
            // texts, or a version that has not started: nothing can have used it
            cur.apply(changes);
            if (validFrom != null && cur.validFrom.isAfter(today)) {
                if (!validFrom.isAfter(today)) {
                    throw refuse("A version that has not started can only start on a future day");
                }
                cur.validFrom = validFrom;
            }
            validate(cur);
            store.rewrite(cur);
            history.record("product", cur.uuid, "SPLA.PRODUCT.UPDATE", "Changed " + cur.key + " v" + cur.version + ": " + changes.keySet(), userId);
            return cur;
        }
        if (cur.validTo != null && !cur.validTo.isAfter(today)) {
            throw refuse(cur.key + " v" + cur.version + " has ended; create a new product or reactivate it with a new version through createSplaProduct under another key");
        }
        LocalDate from = validFrom == null ? today.plusDays(1) : validFrom;
        if (!from.isAfter(today)) {
            throw refuse("A counting change starts on a future GMT day (validfrom must be after " + today + "), so no evaluated day changes");
        }
        Product next = new Product();
        next.key = cur.key;
        next.apply(cur.asMap());
        next.splaPartNumber = cur.splaPartNumber;
        next.splaDescription = cur.splaDescription;
        next.apply(changes);
        next.version = cur.version + 1;
        next.validFrom = from;
        next.validTo = null;
        next.state = "active";
        validate(next);
        store.end(cur.id, from, false);
        store.insert(next, userId);
        history.record("product", next.uuid, "SPLA.PRODUCT.VERSION", "New version v" + next.version + " of " + next.key + " from " + from + ": " + changes.keySet(), userId);
        return next;
    }

    public Product retire(String uuid, LocalDate validTo, Long userId) {
        Product cur = store.findByUuid(uuid);
        if (cur == null) {
            throw refuse("Unknown licence product " + uuid);
        }
        LocalDate today = guard.today();
        LocalDate to = validTo == null ? today.plusDays(1) : validTo;
        if (!to.isAfter(today)) {
            throw refuse("A product ends on a future GMT day (validto must be after " + today + ")");
        }
        if (cur.validTo != null && !cur.validTo.isAfter(to)) {
            throw refuse(cur.key + " v" + cur.version + " already ends " + cur.validTo);
        }
        if (!cur.validFrom.isBefore(to)) {
            throw refuse("The end day must be after the version's start (" + cur.validFrom + ")");
        }
        store.end(cur.id, to, true);
        cur.validTo = to;
        cur.state = "retired";
        history.record("product", cur.uuid, "SPLA.PRODUCT.RETIRE", "Retired " + cur.key + " v" + cur.version + " from " + to, userId);
        return cur;
    }

    /** Imports the seed file. A key that already exists is skipped, never overwritten. Exemptions that already exist are skipped. */
    public List<SeedResult> importSeed(boolean dryRun, Long userId) {
        JsonNode root;
        try (InputStream in = CatalogueManager.class.getResourceAsStream(SEED_RESOURCE)) {
            if (in == null) {
                throw new CloudRuntimeException("The catalogue seed is missing from the plugin");
            }
            root = MAPPER.readTree(in);
        } catch (IOException e) {
            throw new CloudRuntimeException("Cannot read the catalogue seed: " + e.getMessage(), e);
        }
        List<SeedResult> out = new ArrayList<>();
        for (JsonNode n : root.path("products")) {
            Map<String, String> spec = flatten(n);
            String key = spec.remove("key");
            Product probe = new Product();
            probe.key = key;
            probe.apply(spec);
            probe.validFrom = guard.today();
            validate(probe);
            if (store.latest(key) != null) {
                out.add(new SeedResult("product", key, "skipped", "already exists"));
                continue;
            }
            if (!dryRun) {
                create(spec, key, guard.today(), userId);
            }
            out.add(new SeedResult("product", key, dryRun ? "would create" : "created", "v1 from " + guard.today()));
        }
        for (JsonNode n : root.path("exemptions")) {
            Map<String, String> spec = flatten(n);
            String detail = spec.get("productkey") + " " + spec.get("scope") + " " + spec.get("domain") + " " + spec.get("reason");
            String r = assignments.importExemption(spec, dryRun, userId);
            out.add(new SeedResult("exemption", spec.get("productkey") + "@" + spec.get("domain"), r, detail));
        }
        return out;
    }

    private static Map<String, String> flatten(JsonNode n) {
        Map<String, String> m = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> it = n.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            m.put(e.getKey(), e.getValue().isNull() ? null : e.getValue().asText());
        }
        return m;
    }

    private static void validate(Product p) {
        try {
            p.validate();
        } catch (CloudRuntimeException e) {
            throw refuse(e.getMessage());
        }
    }

    private static ServerApiException refuse(String m) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, m);
    }
}
