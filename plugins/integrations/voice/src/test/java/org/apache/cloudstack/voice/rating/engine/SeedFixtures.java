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
package org.apache.cloudstack.voice.rating.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.voice.spi.CallToRate;

/**
 * What the tests rate with. The rules and the two launch offerings are read from the TSV files that {@code tools/db_check_rating.sh} dumps from
 * MariaDB after applying {@code voice-rating.sql}, so the tests exercise what the SQL really seeds (the script diffs the dump against these files).
 */
final class SeedFixtures {
    private SeedFixtures() {
    }

    static List<String[]> tsv(String resource) {
        List<String[]> out = new ArrayList<>();
        try (InputStream in = SeedFixtures.class.getResourceAsStream("/rating/" + resource);
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                out.add(line.split("\t", -1));
            }
        } catch (IOException e) {
            throw new IllegalStateException(resource, e);
        }
        return out;
    }

    private static String nul(String v) {
        return "-".equals(v) ? null : v;
    }

    static List<CategoryRule> rules() {
        List<CategoryRule> out = new ArrayList<>();
        for (String[] f : tsv("seed-rules.tsv")) {
            out.add(new CategoryRule(out.size() + 1, Integer.parseInt(f[0]), nul(f[1]), nul(f[2]), nul(f[3]), nul(f[4]), f[5]));
        }
        return out;
    }

    static RateCard card(long id, String name) {
        Map<String, RateRow> rates = new LinkedHashMap<>();
        String plan = null;
        String cats = null;
        for (String[] f : tsv("seed-offerings.tsv")) {
            if (!f[0].equals(name)) {
                continue;
            }
            plan = f[1];
            cats = f[2];
            rates.put(f[3], new RateRow(f[3], "markup".equals(f[4]), new BigDecimal(f[5]), new BigDecimal(f[6]), new BigDecimal(f[7]), nul(f[8]) == null ? null : new BigDecimal(f[8])));
        }
        return new RateCard(id, name, plan, new LinkedHashSet<>(Arrays.asList(cats.split(","))), null, rates);
    }

    static Map<String, BigDecimal> didPrices(String name) {
        Map<String, BigDecimal> out = new LinkedHashMap<>();
        for (String[] f : tsv("seed-did-prices.tsv")) {
            if (f[0].equals(name)) {
                out.put(f[1], new BigDecimal(f[2]));
            }
        }
        return out;
    }

    /** The invoice rows as calls; {@code cdrId} is the 1-based data row. */
    static List<CallToRate> invoice(InputStream csv) throws IOException {
        List<CallToRate> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(csv, StandardCharsets.UTF_8))) {
            String line;
            long n = 0;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || CdrLine.isHeader(line)) {
                    continue;
                }
                out.add(CdrLine.parse(++n, line).call);
            }
        }
        return out;
    }

    static List<CallToRate> invoice() throws IOException {
        return invoice(SeedFixtures.class.getResourceAsStream("/rating/invoice-860064-anon.csv"));
    }

    static List<CallToRate> invoice(Path file) throws IOException {
        return invoice(Files.newInputStream(file));
    }
}
