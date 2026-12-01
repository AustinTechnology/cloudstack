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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.cloudstack.voice.carrier.CarrierIpndCreate;
import org.apache.commons.lang3.StringUtils;

/**
 * The address rules of emergency locations (DESIGN 21.3a, IPND-LOCID 3.6): the LocID format, Carbon {@code raw_data} to the OTW create form,
 * the bulk-match query built from a stored IPND record, and the automatic-match rule. Pure functions, no I/O.
 */
public final class IpndAddress {
    static final Pattern LOCID = Pattern.compile("^LOC\\d{12}$");
    private static final Pattern BRACKETS = Pattern.compile("^(.*?)\\s*\\(([^)]*)\\)\\s*(,.*)?$");
    private static final Pattern NUMBER = Pattern.compile("^(\\d+)([A-Za-z]*)$");

    /** Carbon unit type codes to IPND building types; the components form only takes a plain unit number, so others go as free text. */
    static final Map<String, String> UNIT_TYPES = new HashMap<>();
    /** Common AS4590 road type codes to the full names OTW's street-type list uses ({@code /voice/ipnd/json_street_types}). */
    static final Map<String, String> ROAD_TYPES = new HashMap<>();

    static {
        UNIT_TYPES.put("UNIT", "U");
        UNIT_TYPES.put("SHOP", "SP");
        UNIT_TYPES.put("OFFC", "OE");
        UNIT_TYPES.put("SUITE", "SE");
        UNIT_TYPES.put("SE", "SE");
        String[][] roads = {{"ST", "STREET"}, {"RD", "ROAD"}, {"AV", "AVENUE"}, {"AVE", "AVENUE"}, {"PDE", "PARADE"}, {"TCE", "TERRACE"}, {"WAY", "WAY"},
            {"HWY", "HIGHWAY"}, {"CR", "CRESCENT"}, {"CRES", "CRESCENT"}, {"CT", "COURT"}, {"DR", "DRIVE"}, {"PL", "PLACE"}, {"LANE", "LANE"}, {"LN", "LANE"},
            {"CL", "CLOSE"}, {"BVD", "BOULEVARD"}, {"BLVD", "BOULEVARD"}, {"CCT", "CIRCUIT"}, {"ESP", "ESPLANADE"}, {"GR", "GROVE"}, {"GRV", "GROVE"},
            {"RISE", "RISE"}, {"LOOP", "LOOP"}, {"MEWS", "MEWS"}, {"ROW", "ROW"}, {"SQ", "SQUARE"}, {"CIR", "CIRCLE"}, {"PKWY", "PARKWAY"},
            {"WALK", "WALK"}, {"VIEW", "VIEW"}, {"GDNS", "GARDENS"}, {"RTT", "RETREAT"}, {"CNR", "CORNER"}, {"ARC", "ARCADE"}, {"APP", "APPROACH"},
            {"BEND", "BEND"}, {"CH", "CHASE"}, {"GLEN", "GLEN"}, {"PASS", "PASS"}, {"RDG", "RIDGE"}, {"TRL", "TRAIL"}, {"FWY", "FREEWAY"}};
        for (String[] r : roads) {
            ROAD_TYPES.put(r[0], r[1]);
        }
    }

    private IpndAddress() {
    }

    /** The LocID in canonical form ({@code LOC} + 12 digits); refuses anything else. A blank input is {@code null} (no LocID). */
    public static String locId(String s) {
        if (StringUtils.isBlank(s)) {
            return null;
        }
        String v = s.trim().toUpperCase(Locale.ROOT).replace(" ", "");
        if (!LOCID.matcher(v).matches()) {
            throw new IllegalArgumentException("A LocID is LOC followed by 12 digits, for example LOC000123456789");
        }
        return v;
    }

    private static String p(Map<String, String> parts, String k) {
        String v = parts == null ? null : parts.get(k);
        return StringUtils.isBlank(v) ? null : v.trim();
    }

    static String postcode(String pc) {
        if (pc == null) {
            return null;
        }
        String d = pc.replaceAll("[^0-9]", "");
        return d.isEmpty() ? null : StringUtils.leftPad(d, 4, '0');
    }

    /** "12 ST GEORGES TERRACE (LEVEL 7), PERTH WA 6000" becomes "LEVEL 7, 12 ST GEORGES TERRACE, PERTH WA 6000" (IPND-LOCID 3.6 send rule). */
    static String bracketsToPrefix(String formatted) {
        if (formatted == null) {
            return null;
        }
        Matcher m = BRACKETS.matcher(formatted.trim());
        if (!m.matches()) {
            return formatted.trim();
        }
        String rest = m.group(3) == null ? "" : m.group(3);
        return (m.group(2).trim() + ", " + m.group(1).trim() + rest).trim();
    }

    /** The full street type: the word after the road name in Carbon's formatted address, else the code table; null when neither knows it. */
    static String streetType(Map<String, String> parts, String formatted) {
        String name = p(parts, "road_name");
        String code = p(parts, "road_type_code");
        if (code == null) {
            return null;
        }
        if (name != null && formatted != null) {
            String f = formatted.toUpperCase(Locale.ROOT);
            int i = f.indexOf(name.toUpperCase(Locale.ROOT) + " ");
            if (i >= 0) {
                String after = f.substring(i + name.length() + 1).split("[,(]")[0].trim();
                String word = after.split("\\s+")[0];
                if (!word.isEmpty() && !word.matches(".*\\d.*") && (word.equals(ROAD_TYPES.get(code.toUpperCase(Locale.ROOT))) || !ROAD_TYPES.containsKey(code.toUpperCase(Locale.ROOT)))) {
                    return word;
                }
            }
        }
        return ROAD_TYPES.get(code.toUpperCase(Locale.ROOT));
    }

    /** Carbon unit type codes to OTW's flat types (the step-2 override list); a code missing here goes as free text. */
    static final Map<String, String> OTW_FLAT_TYPES = new HashMap<>();
    /** Carbon level type codes to OTW's floor types; no code means "Level". */
    static final Map<String, String> OTW_FLOOR_TYPES = new HashMap<>();

    static {
        String[][] flats = {{"UNIT", "Unit"}, {"SHOP", "Shop"}, {"OFFC", "Office"}, {"SUITE", "Suite"}, {"SE", "Suite"}, {"KSK", "Kiosk"}, {"FCTY", "Factory"},
            {"WHSE", "Warehouse"}, {"APT", "Apartment"}, {"FLAT", "Flat"}, {"RM", "Room"}, {"SHED", "Shed"}, {"STLL", "Stall"}, {"SITE", "Site"}, {"MB", "Marine Berth"}};
        for (String[] f : flats) {
            OTW_FLAT_TYPES.put(f[0], f[1]);
        }
        String[][] floors = {{"L", "Level"}, {"FL", "Floor"}, {"B", "Basement"}, {"M", "Mezzanine"}, {"UG", "Upper Ground"}, {"LG", "Lower Ground"}};
        for (String[] f : floors) {
            OTW_FLOOR_TYPES.put(f[0], f[1]);
        }
    }

    /** The bracketed part of Carbon's formatted address when it names a complex, not a level: "(THE BENTLEY CENTRE)". */
    static String complexName(String formatted) {
        if (formatted == null) {
            return null;
        }
        Matcher m = BRACKETS.matcher(formatted.trim());
        if (!m.matches()) {
            return null;
        }
        String b = m.group(2).trim();
        return b.toUpperCase(Locale.ROOT).matches("(LEVEL|FLOOR|GROUND|BASEMENT|MEZZANINE).*") ? null : b;
    }

    /**
     * The OTW create request for a Carbon candidate (contact and name are added by the caller). Components (street, number, locality) plus the
     * unit, floor and building name that OTW's step-2 overrides set (OTW ignores a level sent at step 1 and its step-1 form has no unit type):
     * whenever there is a street number and the unit and level types are known. Free text (Carbon's formatted address with the bracketed part as
     * a prefix) otherwise: lot-only addresses, unknown unit or level types, street types missing from the table.
     */
    public static CarrierIpndCreate fromParts(Map<String, String> parts, String formatted) {
        CarrierIpndCreate c = new CarrierIpndCreate();
        String unitCode = p(parts, "unit_type_code");
        String levelCode = p(parts, "level_type_code");
        String road1 = p(parts, "road_number_1");
        String road2 = p(parts, "road_number_2");
        String type = streetType(parts, formatted);
        String flatType = unitCode == null ? null : OTW_FLAT_TYPES.get(unitCode.toUpperCase(Locale.ROOT));
        String floorType = p(parts, "level_number") == null ? null : (levelCode == null ? "Level" : OTW_FLOOR_TYPES.get(levelCode.toUpperCase(Locale.ROOT)));
        boolean plain = road1 != null && NUMBER.matcher(road1).matches() && (road2 == null || NUMBER.matcher(road2).matches())
                && (unitCode == null || flatType != null) && (p(parts, "level_number") == null || floorType != null) && type != null
                && p(parts, "road_suffix_code") == null && p(parts, "road_name") != null && p(parts, "locality_name") != null
                && p(parts, "state_territory_code") != null && postcode(p(parts, "postcode")) != null;
        c.expectedAddress = bracketsToPrefix(formatted);
        if (!plain) {
            c.rawAddress = bracketsToPrefix(formatted);
            return c;
        }
        c.flatNumber = unitCode == null ? null : p(parts, "unit_number");
        c.unitType = c.flatNumber == null ? null : flatType;
        c.levelNumber = p(parts, "level_number");
        c.floorType = floorType;
        c.buildingName = complexName(formatted);
        c.number = road2 == null ? road1 : road1 + " - " + road2;
        c.street = p(parts, "road_name");
        c.streetType = type;
        c.locality = p(parts, "locality_name");
        c.state = p(parts, "state_territory_code").toUpperCase(Locale.ROOT);
        c.postcode = postcode(p(parts, "postcode"));
        return c;
    }

    /** A free-text query from a stored IPND service address (the bulk match sends one per location), e.g. "Unit 13, 210 BARRINGTON ST, BIBRA LAKE WA 6163". */
    public static String query(Map<String, String> s) {
        StringBuilder out = new StringBuilder();
        String bt = s.get("building_type");
        String bn = StringUtils.defaultString(s.get("building_1st_nr")) + StringUtils.defaultString(s.get("building_1st_suffix"));
        if (!bn.isEmpty()) {
            Map<String, String> words = new HashMap<>();
            words.put("U", "Unit");
            words.put("SE", "Suite");
            words.put("SP", "Shop");
            words.put("OE", "Office");
            out.append(words.getOrDefault(StringUtils.defaultString(bt), StringUtils.defaultString(bt))).append(' ').append(bn).append(", ");
        }
        if (StringUtils.isNotBlank(s.get("building_floor_number"))) {
            out.append("Level ").append(s.get("building_floor_number")).append(", ");
        }
        if (StringUtils.isNotBlank(s.get("building_property"))) {
            out.append(s.get("building_property")).append(", ");
        }
        String num = StringUtils.defaultString(s.get("street_house_nr_1")) + StringUtils.defaultString(s.get("street_house_nr_1_suffix"));
        if (StringUtils.isNotBlank(s.get("street_house_nr_2"))) {
            num += "-" + s.get("street_house_nr_2") + StringUtils.defaultString(s.get("street_house_nr_2_suffix"));
        }
        StringBuilder street = new StringBuilder();
        for (String x : new String[] {num, s.get("street_name_1"), s.get("street_type_1"), s.get("street_suffix_1")}) {
            if (StringUtils.isNotBlank(x)) {
                street.append(street.length() == 0 ? "" : " ").append(x.trim());
            }
        }
        out.append(street).append(", ");
        out.append(StringUtils.defaultString(s.get("address_locality"))).append(' ').append(StringUtils.defaultString(s.get("address_state"))).append(' ')
                .append(StringUtils.defaultString(s.get("address_postcode")));
        return out.toString().replaceAll("\\s+", " ").trim();
    }

    private static String norm(String v) {
        return v == null ? "" : v.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    /**
     * The automatic-match rule (DESIGN 21.3a): Carbon's candidate equals the stored record on unit type and number, level, road numbers, road
     * name and type, locality, state and postcode. Anything else needs a person's pick.
     */
    public static boolean autoMatch(Map<String, String> service, Map<String, String> parts) {
        String unit = p(parts, "unit_type_code");
        String mappedUnit = unit == null ? "" : StringUtils.defaultString(UNIT_TYPES.get(unit.toUpperCase(Locale.ROOT)), "?" + unit);
        String num1 = StringUtils.defaultString(service.get("street_house_nr_1")) + StringUtils.defaultString(service.get("street_house_nr_1_suffix"));
        String num2 = StringUtils.defaultString(service.get("street_house_nr_2")) + StringUtils.defaultString(service.get("street_house_nr_2_suffix"));
        String unitNr = StringUtils.defaultString(service.get("building_1st_nr")) + StringUtils.defaultString(service.get("building_1st_suffix"));
        Map<String, String[]> pairs = new LinkedHashMap<>();
        pairs.put("unit type", new String[] {service.get("building_type"), mappedUnit});
        pairs.put("unit", new String[] {unitNr, p(parts, "unit_number")});
        pairs.put("level", new String[] {service.get("building_floor_number"), p(parts, "level_number")});
        pairs.put("number", new String[] {num1, p(parts, "road_number_1")});
        pairs.put("number 2", new String[] {num2, p(parts, "road_number_2")});
        pairs.put("road", new String[] {service.get("street_name_1"), p(parts, "road_name")});
        pairs.put("type", new String[] {service.get("street_type_1"), p(parts, "road_type_code")});
        pairs.put("locality", new String[] {service.get("address_locality"), p(parts, "locality_name")});
        pairs.put("state", new String[] {service.get("address_state"), p(parts, "state_territory_code")});
        pairs.put("postcode", new String[] {postcode(service.get("address_postcode")), postcode(p(parts, "postcode"))});
        for (String[] v : pairs.values()) {
            if (!norm(v[0]).equals(norm(v[1]))) {
                return false;
            }
        }
        return true;
    }
}
