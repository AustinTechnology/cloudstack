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
package org.apache.cloudstack.siteconnection.carbon;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.apache.cloudstack.siteconnection.driver.ActionResult;
import org.apache.cloudstack.siteconnection.driver.RemoteService;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Mapping of Carbon payloads, using the shapes captured from the live API (values made up). */
public class CarbonDriverTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final CarbonDriver driver = new CarbonDriver();

    @Test
    public void addressSearchKeepsLocIdFormattedAndTheNonNullRawDataAsText() throws Exception {
        String body = "[{\"location_id\":\"LOC000000000001\",\"formatted\":\"UNIT 13, 210 SAMPLE STREET, BIBRA LAKE WA 6163\",\"raw_data\":{\"unit_type_code\":\"UNIT\","
                + "\"unit_number\":\"13\",\"level_number\":null,\"road_number_1\":210,\"road_name\":\"SAMPLE\",\"road_type_code\":\"ST\",\"postcode\":6163,"
                + "\"secondary_complex_name\":\"\"}},{\"formatted\":\"no id\"},{\"location_id\":\"LOC000000000002\",\"formatted\":\"2 X ST\","
                + "\"raw_data\":\"{\\\"road_number_1\\\":\\\"2\\\"}\"}]";
        java.util.List<org.apache.cloudstack.siteconnection.spi.AddressCandidate> l = CarbonDriver.parseAddresses(mapper.readTree(body), mapper);
        assertEquals(2, l.size());
        assertEquals("LOC000000000001", l.get(0).locId);
        assertEquals("210", l.get(0).parts.get("road_number_1"));
        assertEquals("6163", l.get(0).parts.get("postcode"));
        assertFalse(l.get(0).parts.containsKey("level_number") || l.get(0).parts.containsKey("secondary_complex_name"));
        assertEquals("raw_data as a string (the spec's type) is parsed too", "2", l.get(1).parts.get("road_number_1"));
    }

    @Test
    public void mapsNbnService() throws Exception {
        RemoteService r = driver.toRemoteService(mapper.readTree("{\"id\": 123, \"type\": \"nbn\", \"network_type\": \"internet\","
                + "\"alias\": \"Site A\\nNBN: 1 TEST ST, PERTH WA - AVC000000000001\", \"technology\": \"FTTC\", \"status\": \"active\","
                + "\"plan\": {\"plan_id\": -1, \"name\": \"Wholesale NBN 100Mbps/40Mbps\"}, \"tc4_download\": 102400, \"tc4_upload\": 40960,"
                + "\"service_identifier\": \"AVC000000000001\", \"location_id\": \"LOC000000000001\", \"address\": \"1 TEST ST, PERTH WA\","
                + "\"monthly_cost_cents\": 9900, \"nbn_sla\": \"Enhanced - 12 (24/7)\","
                + "\"tags\": [{\"name\": \"AcmeCo\"}, {\"name\": \"NBN\"}],"
                + "\"network\": {\"type\": \"internet\", \"failover\": null, \"ips\": [{\"ip\": \"192.0.2.1/32\", \"type\": \"interface\", \"rdns\": null}]}}"));
        assertEquals("123", r.externalId);
        assertEquals("Site A NBN: 1 TEST ST, PERTH WA - AVC000000000001", r.name);
        assertEquals("INTERNET", r.connectionType);
        assertEquals(Integer.valueOf(100), r.speedDown);
        assertEquals(Integer.valueOf(40), r.speedUp);
        assertEquals("LOC000000000001", r.locationId);
        assertEquals(2, r.tags.size());
        assertTrue(r.ipAddressesJson.contains("192.0.2.1/32"));
        assertTrue(r.detailsJson.contains("Enhanced - 12"));
        assertFalse("cost is not copied into details", r.detailsJson.contains("9900"));
        assertFalse("IPs are not duplicated into details", r.detailsJson.contains("192.0.2.1"));
    }

    @Test
    public void mapsEnterpriseEthernetSpeedAndTechnology() throws Exception {
        RemoteService r = driver.toRemoteService(mapper.readTree("{\"id\": 9, \"type\": \"nbnee\", \"network_type\": \"layer2\","
                + "\"low_cos\": 250, \"high_cos\": 0, \"tags\": [], \"network\": {\"ips\": []}}"));
        assertEquals("L2", r.connectionType);
        assertEquals("Enterprise Ethernet", r.technology);
        assertEquals(Integer.valueOf(250), r.speedDown);
        assertEquals(Integer.valueOf(250), r.speedUp);
        assertNull(r.planName);
    }

    @Test
    public void testStates() throws Exception {
        ActionResult running = driver.fromTest(mapper.readTree("{\"id\": 2, \"type\": \"Loopback\", \"status\": \"InProgress\", \"result\": null}"));
        assertEquals("Running", running.state);
        assertEquals("2", running.externalRef);
        assertFalse(running.isFinished());
        ActionResult queued = driver.fromTest(mapper.readTree("{\"id\": 25428353, \"type\": \"Loopback\", \"status\": \"WaitingToBeQueued\","
                + "\"result\": null, \"completed_at\": null}"));
        assertEquals("Running", queued.state);
        assertFalse(queued.isFinished());
        ActionResult done = driver.fromTest(mapper.readTree("{\"id\": 2, \"status\": \"Completed\", \"result\": \"Passed\", \"completed_at\": \"2026-11-26T11:45:00Z\"}"));
        assertEquals("Completed", done.state);
        assertEquals("Passed", done.result);
        assertEquals("Failed", driver.fromTest(mapper.readTree("{\"id\": 2, \"status\": \"Failed\"}")).state);
    }

    @Test
    public void mplsType() {
        assertEquals("MPLS", CarbonDriver.connectionType("mpls"));
        assertTrue(CarbonDriver.DISRUPTIVE.contains("portreset"));
        assertFalse(CarbonDriver.DISRUPTIVE.contains("loopback"));
    }

    @Test
    public void lineStateMetrics() {
        java.util.Map<String, Double> m = driver.metrics("linestate", "{\"id\": 1, \"status\": \"Completed\", \"output\": {\"operationalStatus\": \"Up\","
                + "\"currentSyncRate\": {\"downstream\": 104000, \"upstream\": 41000}, \"attainableRate\": {\"downstream\": 120000, \"upstream\": 45000},"
                + "\"noiseMarginAverage\": {\"downstream\": \"6.1 dB\", \"upstream\": \"8\"}, \"estimatedDistanceToNodeMeters\": 420}}");
        assertEquals(Double.valueOf(104000), m.get("sync_down"));
        assertEquals(Double.valueOf(45000), m.get("attainable_up"));
        assertEquals(Double.valueOf(6.1), m.get("snr_down"));
        assertEquals(Double.valueOf(1.0), m.get("line_up"));
        assertEquals(Double.valueOf(420), m.get("distance_m"));
        assertTrue(driver.metrics("loopback", "{}").isEmpty());
    }

    @Test
    public void scheduledOutage() throws Exception {
        org.apache.cloudstack.siteconnection.driver.Outage o = driver.outage("scheduledNbnOutages", "Scheduled",
                mapper.readTree("{\"start_date\": \"2026-12-01 00:00:00\", \"end_date\": \"2026-12-01 06:00:00\", \"duration\": 360}"));
        assertEquals("Scheduled", o.kind);
        assertEquals("Scheduled NBN maintenance", o.title);
        // 00:00 Melbourne summer time (UTC+11) is 13:00 UTC the previous day
        assertEquals(java.time.Instant.parse("2026-11-30T13:00:00Z"), o.start.toInstant());
        assertEquals(6 * 3600_000L, o.end.getTime() - o.start.getTime());
        assertTrue(o.key.startsWith("scheduledNbnOutages:"));
        assertEquals(java.time.Instant.parse("2026-11-26T11:44:12Z"), CarbonDriver.parseTime("2026-11-26T11:44:12Z").toInstant());
    }

    @Test
    public void pendingPlanChange() throws Exception {
        org.apache.cloudstack.siteconnection.driver.PlanOptions.Plan p = driver.plan(mapper.readTree("{\"date\": \"2026-12-20\", \"plan\": \"Wholesale NBN 500Mbps/50Mbps\"}"));
        assertEquals("Wholesale NBN 500Mbps/50Mbps", p.name);
        assertEquals("2026-12-20", p.effective);
        assertEquals(Integer.valueOf(500), p.speedDown);
        assertEquals(Integer.valueOf(50), p.speedUp);
    }
}
