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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.apache.cloudstack.voice.carrier.CarrierIpndCreate;
import org.apache.cloudstack.voice.carrier.CarrierIpndCreated;
import org.junit.Test;

/**
 * The create wizard against the pages captured in Q26 (trimmed, CSRF redacted): Level 2 of a building OTW matched to "UNIT 1" goes through the
 * step-2 overrides, step 3 gets the name and the unlisted code, and the new id is read from the redirect and the list.
 */
public class OtwIpndWizardTest {
    private static final String LIST = "/voice/ipnd/json_locations";

    private static OtwNumbers numbers(FakeOtwTransport fake) {
        OtwSession.Config c = new OtwSession.Config();
        c.username = "svc-user";
        c.password = "s3cret-pw";
        c.accountRef = "237082";
        c.netsipAccount = "10624";
        return new OtwNumbers(new OtwSession(c, fake, prio -> { }));
    }

    private static CarrierIpndCreate office() {
        CarrierIpndCreate c = new CarrierIpndCreate();
        c.contactName1 = "Example Pty Ltd";
        c.contactPhone = "0800000000";
        c.levelNumber = "2";
        c.number = "541";
        c.street = "HAY";
        c.streetType = "STREET";
        c.locality = "SUBIACO";
        c.state = "WA";
        c.postcode = "6008";
        c.locationName = "Example, SUBIACO, WA";
        return c;
    }

    private static FakeOtwTransport portal(String step2) {
        return new FakeOtwTransport().loginOk()
                .on("GET", LIST, FakeOtwTransport.json("{\"count\":1,\"results\":[{\"ipnd_location_id\":101,\"ipnd_location_name\":\"Old\",\"missing_fields\":[]}]}"),
                        FakeOtwTransport.json("{\"count\":2,\"results\":[{\"ipnd_location_id\":101,\"ipnd_location_name\":\"Old\",\"missing_fields\":[]},"
                                + "{\"ipnd_location_id\":116332,\"ipnd_location_name\":\"Example, SUBIACO, WA\",\"missing_fields\":[]}]}"))
                .on("GET", "/voice/ipnd/add/step1", FakeOtwTransport.html("/voice/ipnd/add/step1", FakeOtwTransport.resource("ipnd_add_step1.html")))
                .on("POST", "/voice/ipnd/add/step2", FakeOtwTransport.html("/voice/ipnd/add/step2", FakeOtwTransport.resource(step2)))
                .on("POST", "/voice/ipnd/add/step3", FakeOtwTransport.html("/voice/ipnd/add/step3", FakeOtwTransport.resource("ipnd_add_step3.html")))
                .on("POST", "/voice/ipnd/add/step4", FakeOtwTransport.html("/voice/ipnd/location/116332", "<html>location</html>"));
    }

    @Test
    public void aLevelOtwIgnoredIsSetThroughTheOverridesAndTheNameReplacesThePrefill() {
        FakeOtwTransport fake = portal("ipnd_add_step2.html");
        CarrierIpndCreated made = numbers(fake).createIpnd(office());
        assertEquals("116332", made.carrierId);
        FakeOtwTransport.Seen s1 = fake.last("POST", "/voice/ipnd/add/step2");
        assertEquals("on", s1.get("address-components-mode"));
        assertNull(s1.get("address-free-text--mode"));
        assertEquals("STREET", s1.get("street_type"));
        FakeOtwTransport.Seen s2 = fake.last("POST", "/voice/ipnd/add/step3");
        assertEquals("the adjust form was posted", "HAY STREET SUBIACO WA 6008", s2.get("base_address"));
        assertEquals("Not a Flat", s2.get("ipnd_building_type_override"));
        assertEquals("", s2.get("ipnd_flat_override"));
        assertEquals("Level", s2.get("ipnd_floor_type_override"));
        assertEquals("2", s2.get("ipnd_floor_override"));
        assertEquals("541", s2.get("ipnd_building_number_override"));
        assertEquals("GAWA_163158194", s2.get("address"));
        FakeOtwTransport.Seen s3 = fake.last("POST", "/voice/ipnd/add/step4");
        assertEquals("Example, SUBIACO, WA", s3.get("location_name"));
        assertEquals("UL", s3.get("list_code"));
        assertEquals("B", s3.get("usage_code"));
        assertTrue(made.trace.toString().contains("ignored the LEVEL"));
    }

    @Test
    public void theExactMatchedAddressIsConfirmedAsIs() {
        FakeOtwTransport fake = portal("ipnd_add_step2.html");
        CarrierIpndCreate c = office();
        c.levelNumber = null;
        c.flatNumber = "1";
        numbers(fake).createIpnd(c);
        FakeOtwTransport.Seen s2 = fake.last("POST", "/voice/ipnd/add/step3");
        assertNull("the confirm form has no overrides", s2.get("ipnd_building_type_override"));
        assertEquals("GAWA_163158194", s2.get("address"));
    }

    @Test
    public void anAddressOtwCannotMatchIsRefusedBeforeAnythingIsNamed() {
        FakeOtwTransport fake = portal("ipnd_add_step2_nomatch.html");
        CarrierIpndCreate c = office();
        c.rawAddress = "1 Nonexistent Road, Subiaco WA 6008";
        try {
            numbers(fake).createIpnd(c);
            fail("must refuse");
        } catch (OtwException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("no address") && e.getMessage().contains("Nothing was created"));
        }
        assertEquals(0, fake.count("POST", "/voice/ipnd/add/step3"));
    }
}
