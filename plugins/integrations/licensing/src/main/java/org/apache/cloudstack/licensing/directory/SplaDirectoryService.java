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
package org.apache.cloudstack.licensing.directory;

import java.util.List;

import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryCredentialsResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryRefreshResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectorySourceResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaDirectoryTestResponse;
import org.apache.cloudstack.licensing.directory.api.response.SplaUserCountResponse;

/** The directory lane's API surface (DESIGN 6, 12). Every call is root-admin only. */
public interface SplaDirectoryService {
    List<SplaDirectorySourceResponse> listSources(String id, String domainId, boolean includeRemoved);

    SplaDirectorySourceResponse createSource(String domainId, String tenantId, String groupId, String groupName, String productKeys, Boolean enabled);

    SplaDirectorySourceResponse updateSource(String id, String tenantId, String groupId, String groupName, String productKeys, Boolean enabled);

    SplaDirectorySourceResponse deleteSource(String id);

    SplaDirectoryTestResponse testSource(String id, String tenantId, String groupId);

    SplaDirectoryRefreshResponse refresh(String id, String domainId);

    List<SplaUserCountResponse> listCounts(String id, String domainId, String from, String to);

    SplaDirectoryCredentialsResponse updateCredentials(String clientId, String clientSecret);
}
