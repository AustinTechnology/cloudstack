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
package org.apache.cloudstack.voice.numbers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.cloudstack.voice.carrier.CarrierIpndCreate;
import org.junit.Test;

/** The address rules of DESIGN 21.3a on Carbon raw_data shapes seen live (values synthetic): what goes to OTW as components, what as free text. */
public class IpndAddressTest {

    private static Map<String, String> parts(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    public void aPlainStreetNumberGoesAsComponentsWithTheFullStreetTypeAndAPaddedPostcode() {
        CarrierIpndCreate c = IpndAddress.fromParts(parts("road_number_1", "79", "road_name", "EXAMPLE", "road_type_code", "PDE", "locality_name", "WELLARD",
                "postcode", "6170", "state_territory_code", "WA"), "79 EXAMPLE PARADE, WELLARD WA 6170");
        assertTrue(c.components());
        assertEquals("79", c.number);
        assertEquals("EXAMPLE", c.street);
        assertEquals("PARADE", c.streetType);
        assertEquals("WELLARD", c.locality);
        assertEquals("WA", c.state);
        assertEquals("6170", c.postcode);
        assertNull(c.flatNumber);
        CarrierIpndCreate nt = IpndAddress.fromParts(parts("road_number_1", "5", "road_name", "SAMPLE", "road_type_code", "ST", "locality_name", "DARWIN",
                "postcode", "800", "state_territory_code", "NT"), "5 SAMPLE STREET, DARWIN NT 0800");
        assertEquals("0800", nt.postcode);
    }

    @Test
    public void aUnitALevelAndARangeStayComponents() {
        CarrierIpndCreate u = IpndAddress.fromParts(parts("unit_type_code", "UNIT", "unit_number", "13", "road_number_1", "210", "road_name", "SAMPLE",
                "road_type_code", "ST", "locality_name", "BIBRA LAKE", "postcode", "6163", "state_territory_code", "WA"), "UNIT 13, 210 SAMPLE STREET, BIBRA LAKE WA 6163");
        assertTrue(u.components());
        assertEquals("13", u.flatNumber);
        CarrierIpndCreate l = IpndAddress.fromParts(parts("level_number", "7", "road_number_1", "12", "road_name", "SAMPLE", "road_type_code", "TCE",
                "locality_name", "PERTH", "postcode", "6000", "state_territory_code", "WA"), "12 SAMPLE TERRACE (LEVEL 7), PERTH WA 6000");
        assertTrue(l.components());
        assertEquals("7", l.levelNumber);
        assertEquals("Level", l.floorType);
        assertEquals("TERRACE", l.streetType);
        assertNull("a bracketed level is not a building name", l.buildingName);
        CarrierIpndCreate r = IpndAddress.fromParts(parts("road_number_1", "14", "road_number_2", "16", "road_name", "SAMPLE", "road_type_code", "RD",
                "locality_name", "MALAGA", "postcode", "6090", "state_territory_code", "WA"), "14-16 SAMPLE ROAD, MALAGA WA 6090");
        assertEquals("14 - 16", r.number);
    }

    @Test
    public void shopsAndComplexesBecomeStepTwoOverridesAndOnlyLotsAndUnknownTypesGoAsFreeText() {
        CarrierIpndCreate shop = IpndAddress.fromParts(parts("unit_type_code", "SHOP", "unit_number", "10", "road_number_1", "9", "road_name", "SAMPLE",
                "road_type_code", "ST", "locality_name", "PERTH", "postcode", "6000", "state_territory_code", "WA"), "SHOP 10, 9 SAMPLE STREET, PERTH WA 6000");
        assertTrue(shop.components());
        assertEquals("Shop", shop.unitType);
        assertEquals("10", shop.flatNumber);
        CarrierIpndCreate centre = IpndAddress.fromParts(parts("road_number_1", "1", "road_name", "SAMPLE", "road_type_code", "ST", "locality_name", "KARDINYA",
                "postcode", "6163", "state_territory_code", "WA"), "1 SAMPLE STREET (KARDINYA SAMPLE CENTRE), KARDINYA WA 6163");
        assertEquals("KARDINYA SAMPLE CENTRE", centre.buildingName);
        assertEquals("KARDINYA SAMPLE CENTRE, 1 SAMPLE STREET, KARDINYA WA 6163", centre.expectedAddress);
        CarrierIpndCreate lot = IpndAddress.fromParts(parts("lot_number", "200", "road_name", "SAMPLE", "road_type_code", "RD", "locality_name", "ADELAIDE",
                "postcode", "5000", "state_territory_code", "SA"), "LOT 200 SAMPLE ROAD, ADELAIDE SA 5000");
        assertFalse(lot.components());
        assertEquals("LOT 200 SAMPLE ROAD, ADELAIDE SA 5000", lot.rawAddress);
        CarrierIpndCreate odd = IpndAddress.fromParts(parts("unit_type_code", "VLLA", "unit_number", "2", "road_number_1", "9", "road_name", "SAMPLE",
                "road_type_code", "ST", "locality_name", "PERTH", "postcode", "6000", "state_territory_code", "WA"), "VILLA 2, 9 SAMPLE STREET, PERTH WA 6000");
        assertFalse("an unknown unit type is not guessed", odd.components());
    }

    @Test
    public void autoMatchNeedsEveryPartEqualAndAMissingLevelIsAPick() {
        Map<String, String> stored = parts("building_type", "U", "building_1st_nr", "13", "street_house_nr_1", "210", "street_name_1", "SAMPLE", "street_type_1", "ST",
                "address_locality", "BIBRA LAKE", "address_state", "WA", "address_postcode", "6163");
        assertTrue(IpndAddress.autoMatch(stored, parts("unit_type_code", "UNIT", "unit_number", "13", "road_number_1", "210", "road_name", "SAMPLE",
                "road_type_code", "ST", "locality_name", "BIBRA LAKE", "postcode", "6163", "state_territory_code", "WA")));
        assertFalse("other unit", IpndAddress.autoMatch(stored, parts("unit_type_code", "UNIT", "unit_number", "14", "road_number_1", "210", "road_name", "SAMPLE",
                "road_type_code", "ST", "locality_name", "BIBRA LAKE", "postcode", "6163", "state_territory_code", "WA")));
        Map<String, String> office = parts("building_floor_type", "L", "building_floor_number", "2", "street_house_nr_1", "541", "street_name_1", "SAMPLE",
                "street_type_1", "ST", "address_locality", "SUBIACO", "address_state", "WA", "address_postcode", "6008");
        assertFalse("the base address of a level-2 office is a pick", IpndAddress.autoMatch(office, parts("road_number_1", "541", "road_name", "SAMPLE",
                "road_type_code", "ST", "locality_name", "SUBIACO", "postcode", "6008", "state_territory_code", "WA")));
        assertEquals("Level 2, 541 SAMPLE ST, SUBIACO WA 6008", IpndAddress.query(office));
        assertEquals("Unit 13, 210 SAMPLE ST, BIBRA LAKE WA 6163", IpndAddress.query(stored));
    }

    @Test
    public void theLocIdIsLocPlusTwelveDigits() {
        assertEquals("LOC000123456789", IpndAddress.locId(" loc000123456789 "));
        assertNull(IpndAddress.locId(""));
        try {
            IpndAddress.locId("GAWA_123");
            fail("a G-NAF id is not a LocID");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("LOC"));
        }
    }
}
