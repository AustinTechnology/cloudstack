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
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.apache.cloudstack.api.response;

import java.util.Map;

import org.junit.Assert;
import org.junit.Test;

import com.google.gson.Gson;

public class ExtensionResponseTest {
    @Test
    public void masksExtensionAndNestedResourceSecretsOnJsonSerialization() {
        ExtensionResponse response = new ExtensionResponse("id", "name", "description", "type");
        response.setDetails(Map.of("secret", "synthetic-secret", "password", "synthetic-password",
                "sshkey", "inline-secret-marker", "smb_credential_ref", "inline-ref-marker", "safe", "visible", "winrm_credential_ref", "hvmigrate/11111111-1111-4111-8111-111111111111/winrm"));
        ExtensionResourceResponse resource = new ExtensionResourceResponse();
        resource.setDetails(Map.of("apiToken", "synthetic-token", "token_ref", "unexpected-marker", "private_key", "synthetic-key",
                "ssh_private_key_ref", "hvmigrate/33333333-3333-4333-8333-333333333333/ssh"));
        response.setResources(java.util.List.of(resource));

        String json = new Gson().toJson(response);

        Assert.assertFalse(json.contains("synthetic-secret"));
        Assert.assertFalse(json.contains("synthetic-password"));
        Assert.assertFalse(json.contains("synthetic-token"));
        Assert.assertFalse(json.contains("inline-secret-marker"));
        Assert.assertFalse(json.contains("inline-ref-marker"));
        Assert.assertFalse(json.contains("unexpected-marker"));
        Assert.assertFalse(json.contains("synthetic-key"));
        Assert.assertTrue(json.contains("********"));
        Assert.assertTrue(json.contains("hvmigrate/11111111-1111-4111-8111-111111111111/winrm"));
        Assert.assertTrue(json.contains("hvmigrate/33333333-3333-4333-8333-333333333333/ssh"));
        Assert.assertTrue(json.contains("visible"));
    }
}
