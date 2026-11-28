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
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.

package org.apache.cloudstack.framework.extensions.credentials;

import java.util.UUID;

import org.junit.Assert;
import org.junit.Test;

public class CredentialRefTest {
    @Test
    public void credentialObjectDoesNotExposeSecretAndZeroesOnClose() throws Exception {
        char[] secret = "synthetic-only".toCharArray();
        ResolvedCredential credential = new ResolvedCredential("lab-user", secret);
        Assert.assertEquals("lab-user", credential.username());
        Assert.assertEquals("ResolvedCredential[redacted]", credential.toString());
        final char[][] escaped = new char[1][];
        credential.useSecret(chars -> { escaped[0] = chars; });
        Assert.assertArrayEquals(new char["synthetic-only".length()], escaped[0]);
        Assert.assertEquals("{}", new com.google.gson.Gson().toJson(credential));
        credential.useSecret(chars -> Assert.assertArrayEquals(secret, chars));
        credential.close();
        Assert.assertEquals("ResolvedCredential[redacted]", credential.toString());
        try {
            credential.useSecret(chars -> Assert.fail("closed"));
            Assert.fail("closed credential must not be readable");
        } catch (IllegalStateException expected) {
            Assert.assertEquals("Credential is closed", expected.getMessage());
        }
    }

    @Test
    public void credentialReferenceRequiresTypedCloudStackId() {
        CredentialRef ref = new CredentialRef(UUID.fromString("11111111-1111-4111-8111-111111111111"),
                CredentialRef.Kind.WINRM_PASSWORD);
        Assert.assertEquals(CredentialRef.Kind.WINRM_PASSWORD, ref.kind());
        Assert.assertThrows(IllegalArgumentException.class,
                () -> new CredentialRef(null, CredentialRef.Kind.SMB_PASSWORD));
    }
}
