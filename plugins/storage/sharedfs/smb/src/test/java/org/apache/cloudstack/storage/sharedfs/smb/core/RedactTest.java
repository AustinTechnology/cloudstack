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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.cloud.utils.StringUtils;

public class RedactTest {
    private static final String CANARY = "Canary-Pass-7-word";

    @Test
    public void jsonSecretsAreMasked() {
        String out = Redact.text("{\"username\":\"svc-join\",\"password\":\"" + CANARY + "\",\"keytab\":\"AAAA\",\"realm\":\"corp.example\"}");
        assertFalse(out, out.contains(CANARY));
        assertFalse(out, out.contains("AAAA"));
        assertTrue(out, out.contains("svc-join"));
        assertTrue(out, out.contains("corp.example"));
    }

    @Test
    public void formSecretsAreMasked() {
        String out = Redact.text("username=svc&password=" + CANARY + "&realm=corp.example");
        assertFalse(out, out.contains(CANARY));
        assertTrue(out, out.contains("realm=corp.example"));
    }

    @Test
    public void nullAndPlainTextPassThrough() {
        assertNull(Redact.text(null));
        assertEquals("Gateway VM deployed", Redact.text("Gateway VM deployed"));
    }

    /**
     * The join command's credential parameter is named {@code password}: CloudStack's own masker already covers that name in the API
     * request log (stock ApiServlet blanks keys containing "password"; StringUtils.cleanString covers the same set), so nothing has to be
     * extended for the identity lane (DESIGN 6.2).
     */
    @Test
    public void theJoinPasswordParameterNameIsCoveredByTheStockMasker() {
        String cleaned = StringUtils.cleanString("command=joinFileServerDomain&id=1&username=svc&password=" + CANARY + "&realm=corp");
        assertFalse(cleaned, cleaned.contains(CANARY));
    }

    @Test
    public void aLongSecretValueDoesNotOverflowTheStack() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 300000; i++) {
            b.append('a');
        }
        String out = Redact.text("{\"password\":\"" + b + "\\\"" + CANARY + "\",\"realm\":\"corp.example\"}");
        assertFalse(out.contains(CANARY));
        assertTrue(out, out.contains("\"realm\":\"corp.example\""));
    }
}
