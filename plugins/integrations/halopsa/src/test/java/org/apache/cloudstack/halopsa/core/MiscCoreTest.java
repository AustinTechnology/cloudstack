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
package org.apache.cloudstack.halopsa.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.halopsa.core.client.HaloJson;
import org.apache.cloudstack.halopsa.core.mapping.MappingImporter;
import org.apache.cloudstack.halopsa.core.metrics.HaloMetricsImpl;
import org.apache.cloudstack.halopsa.core.schema.SchemaInstaller;
import org.apache.cloudstack.halopsa.core.webhook.WebhookVerifier;
import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Small pure-logic checks: effective modes, Halo date conventions, schema file shape, metrics text, webhook verification. */
public class MiscCoreTest {

    @Test
    public void effectiveModeIsTheLowerOfGlobalAndFeature() {
        Map<String, String> cfg = new HashMap<>();
        String[] global = {"dryrun"};
        FeatureModesImpl m = new FeatureModesImpl(cfg::get, () -> global[0]);
        // a feature with no key of its own is off
        assertEquals(Mode.OFF, m.compute(Feature.BILLING));
        cfg.put("halopsa.billing.mode", "live");
        assertEquals(Mode.DRYRUN, m.compute(Feature.BILLING));
        global[0] = "live";
        assertEquals(Mode.LIVE, m.compute(Feature.BILLING));
        cfg.put("halopsa.billing.mode", "dryrun");
        assertEquals(Mode.DRYRUN, m.compute(Feature.BILLING));
        global[0] = "off";
        assertEquals(Mode.OFF, m.compute(Feature.BILLING));
        // core follows only the global key; junk values are safe (global -> dryrun, feature -> off)
        global[0] = "nonsense";
        assertEquals(Mode.DRYRUN, m.compute(Feature.CORE));
        cfg.put("halopsa.tickets.mode", "yes please");
        assertEquals(Mode.OFF, m.compute(Feature.TICKETS));
    }

    @Test
    public void haloDateAndIdSentinels() throws Exception {
        com.fasterxml.jackson.databind.JsonNode t = new ObjectMapper().readTree(getClass().getResourceAsStream("/halopsa/fixtures/core/ticket_dates_sample.json"));
        assertNull(HaloJson.parseDate(t.get("reviewed_date").asText()));
        assertEquals(Instant.parse("2026-11-28T00:00:00Z"), HaloJson.parseDate(t.get("dateoccurred").asText()));
        assertNull(HaloJson.idOrNull(t, "matched_kb_id"));
        assertEquals(Long.valueOf(2977), HaloJson.idOrNull(t, "client_id"));
        assertNull(HaloJson.idOrNull(t, "does_not_exist"));
        assertEquals(Instant.parse("2026-11-28T01:02:03Z"), HaloJson.parseDate("2026-11-28T01:02:03Z"));
        assertEquals(Instant.parse("2026-11-28T00:02:03Z"), HaloJson.parseDate("2026-11-28T01:02:03+01:00"));
        assertNull(HaloJson.parseDate("not a date"));
    }

    @Test
    public void coreSchemaIsPlainIdempotentCreateTables() throws Exception {
        String sql = new String(getClass().getResourceAsStream("/org/apache/cloudstack/halopsa/schema/halopsa-core.sql").readAllBytes(), StandardCharsets.UTF_8);
        List<String> stmts = SchemaInstaller.statements(sql);
        assertEquals(7, stmts.size());
        for (String s : stmts) {
            assertTrue(s.trim().startsWith("CREATE TABLE IF NOT EXISTS `cloud`.`halo_"));
            assertTrue(!s.toUpperCase().contains("FOREIGN KEY") && !s.toUpperCase().contains("DROP "));
        }
        assertTrue(sql.contains("`halo_client_id` bigint NOT NULL"));
    }

    @Test
    public void metricsRenderAsPrometheusText() {
        HaloMetricsImpl m = new HaloMetricsImpl();
        m.counter("halopsa_api_requests_total", 1, "method", "GET", "status", "200");
        m.counter("halopsa_api_requests_total", 2, "method", "GET", "status", "200");
        m.counter("halopsa_api_requests_total", 1, "method", "POST", "status", "500");
        m.gauge("halopsa_unmapped_resources", 7, "type", "VirtualMachine");
        String text = m.render();
        assertTrue(text, text.contains("halopsa_api_requests_total{method=\"GET\",status=\"200\"} 3"));
        assertTrue(text.contains("halopsa_api_requests_total{method=\"POST\",status=\"500\"} 1"));
        assertTrue(text.contains("# TYPE halopsa_unmapped_resources gauge"));
        assertTrue(text.contains("halopsa_unmapped_resources{type=\"VirtualMachine\"} 7"));
    }

    @Test
    public void importerPathsAndDates() {
        assertEquals("/", MappingImporter.pathOf("ROOT"));
        assertEquals("/Lumity/RetSys/", MappingImporter.pathOf("ROOT/Lumity/RetSys"));
        assertEquals("/PlanCare/", MappingImporter.pathOf("ROOT/PlanCare"));
        // a date-only start is 00:00 AWST (UTC+8), not 00:00 UTC
        assertEquals(Instant.parse("2026-11-28T16:00:00Z"), MappingImporter.parseInstant("2026-11-29"));
        assertEquals(Instant.parse("2026-11-29T01:00:00Z"), MappingImporter.parseInstant("2026-11-29T01:00:00Z"));
    }

    @Test
    public void webhookVerification() {
        byte[] body = "{\"event\":\"ticket\"}".getBytes(StandardCharsets.UTF_8);
        Instant now = Instant.parse("2026-11-29T10:00:00Z");
        String basic = "Basic " + java.util.Base64.getEncoder().encodeToString("halo:pw".getBytes(StandardCharsets.UTF_8));
        Map<String, String> h = new HashMap<>();
        h.put("authorization", basic);
        assertEquals(WebhookVerifier.Result.OK, WebhookVerifier.verify(h, body, "halo:pw", false, now, x -> false));
        assertEquals(WebhookVerifier.Result.BAD_AUTH, WebhookVerifier.verify(h, body, "halo:other", false, now, x -> false));
        assertEquals(WebhookVerifier.Result.BAD_AUTH, WebhookVerifier.verify(Collections.emptyMap(), body, "halo:pw", false, now, x -> false));
        assertEquals(WebhookVerifier.Result.REPLAY, WebhookVerifier.verify(h, body, "halo:pw", false, now, x -> x.equals(WebhookVerifier.sha256Hex(body))));
        // HMAC mode with the timestamp window
        Map<String, String> s = new HashMap<>();
        StringBuilder hex = new StringBuilder();
        for (byte b : WebhookVerifier.hmacSha256("key", body)) {
            hex.append(String.format("%02x", b));
        }
        s.put("x-halo-signature", hex.toString());
        s.put("x-halo-date", "2026-11-29T09:58:00Z");
        assertEquals(WebhookVerifier.Result.OK, WebhookVerifier.verify(s, body, "key", true, now, x -> false));
        s.put("x-halo-date", "2026-11-29T09:00:00Z");
        assertEquals(WebhookVerifier.Result.STALE, WebhookVerifier.verify(s, body, "key", true, now, x -> false));
        s.put("x-halo-signature", "00");
        assertEquals(WebhookVerifier.Result.BAD_AUTH, WebhookVerifier.verify(s, body, "key", true, now, x -> false));
    }
}
