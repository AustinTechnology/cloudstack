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
package org.apache.cloudstack.voice.carrier.otw;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.cloudstack.voice.carrier.CarrierIpndCreate;
import org.apache.cloudstack.voice.carrier.CarrierIpndDetail;
import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** The OTW IPND pieces that need no portal: the step-1 form, the step-2 address choice, radio labels and the structured record (values synthetic). */
public class OtwIpndTest {

    @Test
    public void stepOneSwitchesTheAddressModeToMatchWhatIsSent() {
        CarrierIpndCreate c = new CarrierIpndCreate();
        c.contactName1 = "Example Pty Ltd";
        c.contactPhone = "0800000000";
        c.number = "79";
        c.street = "EXAMPLE";
        c.streetType = "PARADE";
        c.locality = "WELLARD";
        c.postcode = "6170";
        c.state = "WA";
        Map<String, Object> ch = OtwNumbers.step1Changes(c);
        assertEquals("on", ch.get("address-components-mode"));
        assertTrue("the free-text checkbox is removed", ch.containsKey("address-free-text--mode") && ch.get("address-free-text--mode") == null);
        assertEquals("PARADE", ch.get("street_type"));
        assertFalse(ch.containsKey("raw_address"));
        c.rawAddress = "SHOP 10, 9 SAMPLE STREET, PERTH WA 6000";
        Map<String, Object> free = OtwNumbers.step1Changes(c);
        assertEquals("on", free.get("address-free-text--mode"));
        assertEquals(c.rawAddress, free.get("raw_address"));
        assertFalse(free.containsKey("street"));
    }

    @Test
    public void stepTwoTakesTheOnlyOrTheMatchingCandidateAndRefusesToGuess() {
        CarrierIpndCreate c = new CarrierIpndCreate();
        c.expectedAddress = "LEVEL 2, 541 SAMPLE STREET, SUBIACO WA 6008";
        Map<String, String> one = new LinkedHashMap<>();
        one.put("G1", "Level 2 541 SAMPLE ST SUBIACO WA 6008");
        assertEquals("G1", OtwNumbers.chooseAddress(one, null, c));
        Map<String, String> two = new LinkedHashMap<>(one);
        two.put("G2", "541 SAMPLE ST SUBIACO WA 6008");
        assertEquals("G1", OtwNumbers.chooseAddress(two, null, c));
        assertEquals("an option the page already checked wins", "G2", OtwNumbers.chooseAddress(two, "G2", c));
        c.expectedAddress = "9 OTHER ROAD, PERTH WA 6000";
        try {
            OtwNumbers.chooseAddress(two, null, c);
            fail("must not guess between candidates");
        } catch (OtwException e) {
            assertTrue(e.getMessage().contains("[G1]") && e.getMessage().contains("[G2]"));
        }
        c.addressChoice = "G2";
        assertEquals(OtwNumbers.chooseAddress(two, null, c), "G2");
    }

    @Test
    public void radioLabelsReadTheTextAfterEachOptionAndIgnoreScripts() {
        String page = "<script>x = \"<label><input type='radio' value='\" + id + \"' name='address'/>\"</script>"
                + "<form method=\"post\" action=\"/voice/ipnd/add/step3\"><label><input type='radio' value='GAWA_1' name='address'/>LEVEL 2, 541 SAMPLE ST</label>"
                + "<label><input type=\"radio\" name=\"address\" value=\"GAWA_2\"> 541 SAMPLE ST </label></form>";
        Map<String, String> l = OtwForms.radioLabels(page, "address");
        assertEquals(2, l.size());
        assertEquals("LEVEL 2, 541 SAMPLE ST", l.get("GAWA_1"));
        assertEquals("541 SAMPLE ST", l.get("GAWA_2"));
    }

    @Test
    public void theStructuredRecordKeepsServiceFieldsAndNotesADifferentDirectoryAddress() throws Exception {
        String json = "{\"location\":\"Example, WELLARD, WA\",\"customer_contact_name_1\":\"Example Pty Ltd\",\"customer_contact_name_2\":\"\","
                + "\"customer_contact_nr\":\"0800000000\",\"list_code\":\"UL\",\"usage_code\":\"B\",\"update_date\":\"2026-12-02 10:00:00\","
                + "\"service_address\":186741,\"service_street_house_nr_1\":\"79\",\"service_street_name_1\":\"EXAMPLE\",\"service_street_type_1\":\"PDE\","
                + "\"service_building_type\":\"\",\"directory_street_house_nr_1\":\"79\",\"directory_street_name_1\":\"EXAMPLE\",\"directory_street_type_1\":\"PDE\","
                + "\"directory_building_type\":\"\"}";
        CarrierIpndDetail d = OtwNumbers.parseIpndDetail("1", new ObjectMapper().readTree(json));
        assertEquals("Example Pty Ltd", d.contactName);
        assertEquals("UL", d.listCode);
        assertEquals("PDE", d.service.get("street_type_1"));
        assertFalse("blank and id fields are dropped", d.service.containsKey("building_type") || d.service.containsKey("address"));
        assertFalse(d.directoryDiffers);
    }
}
