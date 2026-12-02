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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The four calls of the Proxmox REST API this lane makes. Production wraps {@code core.pve.PveRest} ({@link PveRestApi}); the tests use a scripted
 * stand-in, because the restore lane's real catalogue and a lab PVE are not part of this lane's build. Every method returns the {@code data} node.
 */
public interface PveApi {
    JsonNode get(String path, Map<String, String> query);

    JsonNode post(String path, Map<String, String> form);

    JsonNode put(String path, Map<String, String> form);

    JsonNode delete(String path, Map<String, String> query);
}
