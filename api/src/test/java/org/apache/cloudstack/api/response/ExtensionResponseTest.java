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
                "safe", "visible", "winrm_credential_ref", "hvmigrate/source/winrm"));
        ExtensionResourceResponse resource = new ExtensionResourceResponse();
        resource.setDetails(Map.of("apiToken", "synthetic-token", "private_key", "synthetic-key",
                "ssh_private_key_ref", "hvmigrate/target/ssh"));
        response.setResources(java.util.List.of(resource));

        String json = new Gson().toJson(response);

        Assert.assertFalse(json.contains("synthetic-secret"));
        Assert.assertFalse(json.contains("synthetic-password"));
        Assert.assertFalse(json.contains("synthetic-token"));
        Assert.assertFalse(json.contains("synthetic-key"));
        Assert.assertTrue(json.contains("********"));
        Assert.assertTrue(json.contains("hvmigrate/source/winrm"));
        Assert.assertTrue(json.contains("hvmigrate/target/ssh"));
        Assert.assertTrue(json.contains("visible"));
    }
}
