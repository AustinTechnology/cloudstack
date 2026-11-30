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
package org.apache.cloudstack.voice.phones;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.apache.cloudstack.voice.yeastar.YeastarConnection;
import org.apache.cloudstack.voice.yeastar.YeastarException;
import org.apache.cloudstack.voice.yeastar.YeastarSession;
import org.apache.cloudstack.voice.yeastar.YeastarTransport;
import org.junit.Test;

/** The phone/* client over the live compatibility shapes of the lab PSE (JW-WA-PBX01, 83.25.0.27) and the documented phone/search rows. */
public class YeastarPhonesTest {
    private static String fixture(String name) {
        try (InputStream in = YeastarPhonesTest.class.getResourceAsStream("/phones/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private static final String TOKEN = "{\"errcode\":0,\"errmsg\":\"SUCCESS\",\"access_token\":\"T\",\"access_token_expire_time\":1800}";

    private static YeastarPhones phones(java.util.function.BiFunction<String, String, String> answer, List<String> urls) {
        YeastarTransport t = new YeastarTransport() {
            @Override
            public String get(String url) {
                urls.add(url);
                return url.contains("get_token") ? TOKEN : answer.apply(url, null);
            }

            @Override
            public String post(String url, String body) {
                urls.add(url + " " + body);
                return url.contains("get_token") ? TOKEN : answer.apply(url, body);
            }
        };
        return new YeastarPhones(new YeastarSession(new YeastarConnection("https://pbx.example.com:8088", "id", "secret", null), t, System::currentTimeMillis, ms -> { }));
    }

    @Test
    public void searchParsesRowsMacsAndUnassigned() {
        YeastarPhones p = phones((u, b) -> fixture("phone_search_two.json"), new ArrayList<>());
        List<YeastarPhones.PhoneRec> rows = p.search(null);
        assertEquals(2, rows.size());
        assertEquals("805EC0112233", rows.get(0).mac);
        assertTrue(rows.get(0).registered());
        assertEquals("201", rows.get(0).extNumber);
        assertEquals("108.86.0.20", rows.get(0).firmware);
        assertNull("Unassigned is no extension", rows.get(1).extNumber);
        assertNull("an empty string is not a name", rows.get(1).extName);
        assertFalse(rows.get(1).registered());
    }

    @Test
    public void nullDataIsAnEmptyInventory() {
        assertTrue(phones((u, b) -> "{\"errcode\":0,\"errmsg\":\"SUCCESS\",\"total_number\":0,\"data\":null}", new ArrayList<>()).search(null).isEmpty());
    }

    @Test
    public void getReadsMethodAndPin() {
        YeastarPhones.PhoneRec r = phones((u, b) -> fixture("phone_get.json"), new ArrayList<>()).get(8);
        assertEquals("rps", r.method);
        assertEquals("123456", r.rpsPin);
    }

    @Test
    public void compatibilityUsesTextForTemplatesAndValueForMethodsAndModels() {
        List<String> urls = new ArrayList<>();
        YeastarPhones p = phones((u, b) -> fixture(u.contains("phone_template") ? "compat_templates.json" : u.contains("autop_method") ? "compat_methods.json" : "compat_models.json"), urls);
        assertEquals(List.of("YSDP_YealinkT4"), p.templates("SIP-T46U"));
        assertEquals(List.of("pnp", "dhcp"), p.methods("SIP-T46U"));
        assertEquals(List.of("AX83H", "CP920", "SIP-T46U"), p.models());
        assertTrue(urls.stream().anyMatch(u -> u.contains("menu=phone_template") && u.contains("vendor=Yealink") && u.contains("model=SIP-T46U")));
    }

    @Test
    public void optionsKeepTypeTemplateIdAndNeverTheProvisioningUrl() {
        YeastarPhones p = phones((u, b) -> fixture(u.contains("phone_template") ? "compat_templates.json" : u.contains("autop_method") ? "compat_methods.json" : "compat_models.json"), new ArrayList<>());
        List<YeastarPhones.ModelOpt> models = p.modelOptions();
        assertEquals(3, models.size());
        assertEquals("CP920", models.get(1).value);
        assertEquals("Conferencephone", models.get(1).type);
        assertEquals("Deskphone", models.get(2).type);
        List<YeastarPhones.TemplateOpt> tpls = p.templateOptions("SIP-T46U");
        assertEquals("YSDP_YealinkT4", tpls.get(0).name);
        assertEquals("94", tpls.get(0).id);
        // the text of an autop_method option is the provisioning URL with its token: only the value is read
        assertEquals(List.of("pnp", "dhcp"), p.methods("SIP-T46U"));
        assertFalse(YeastarPhones.parseMethods(com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode()).contains("https"));
    }

    @Test
    public void absentOrNullDataIsNoOptions() {
        com.fasterxml.jackson.databind.JsonNode none = com.fasterxml.jackson.databind.node.NullNode.getInstance();
        assertTrue(YeastarPhones.parseModels(none).isEmpty());
        assertTrue(YeastarPhones.parseTemplates(none).isEmpty());
        assertTrue(YeastarPhones.parseMethods(none).isEmpty());
    }

    @Test
    public void writesCarryTheDocumentedBodies() {
        assertEquals("{\"vendor\":\"Yealink\",\"model\":\"SIP-T46U\",\"template_name\":\"YSDP_YealinkT4\",\"provisioning_method\":\"rps\",\"phone_list\":[{\"mac\":\"805EC0112233\",\"ext_id\":11}]}",
                YeastarPhones.createPayload("SIP-T46U", "YSDP_YealinkT4", "rps", "805EC0112233", 11));
        assertEquals("{\"batch_id_list\":[8],\"phone_list\":[{\"id\":8,\"mac\":\"805EC0112233\",\"ext_id\":12}]}", YeastarPhones.updatePayload(8, "805EC0112233", 12));
        assertEquals("{\"batch_id_list\":[8]}", YeastarPhones.idsPayload(8));
        List<String> urls = new ArrayList<>();
        phones((u, b) -> "{\"errcode\":0,\"errmsg\":\"SUCCESS\"}", urls).batchDelete(8);
        assertTrue(urls.get(urls.size() - 1), urls.get(urls.size() - 1).contains("phone/batchdelete?access_token=T") && urls.get(urls.size() - 1).endsWith("{\"batch_id_list\":[8]}"));
    }

    @Test
    public void aPartialSuccessIsAnError() {
        try {
            phones((u, b) -> "{\"errcode\":1,\"errmsg\":\"PARTIAL SUCCESS\"}", new ArrayList<>()).batchReboot(8);
            fail();
        } catch (YeastarException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("PBX error 1 PARTIAL SUCCESS"));
        }
    }

    @Test
    public void macNormalisation() {
        assertEquals("805EC0112233", YeastarPhones.normalizeMac("80:5e:c0:11:22:33"));
        assertEquals("805EC0112233", YeastarPhones.normalizeMac("805e.c011.2233"));
        assertNull(YeastarPhones.normalizeMac("80:5e:c0:11:22"));
        assertNull(YeastarPhones.normalizeMac("zz5ec0112233"));
        assertNull(YeastarPhones.normalizeMac(null));
    }

    @Test
    public void firmwareComparison() {
        assertTrue(PhoneRow.compareFirmware("108.86.0.20", "108.85.0.5") > 0);
        assertTrue(PhoneRow.compareFirmware("96.86.0.20", "108.1.0.0") < 0);
        assertEquals(0, PhoneRow.compareFirmware("1.2", "1.2.0"));
    }
}
