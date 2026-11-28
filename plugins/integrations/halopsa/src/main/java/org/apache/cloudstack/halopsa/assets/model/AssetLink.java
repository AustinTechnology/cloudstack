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
package org.apache.cloudstack.halopsa.assets.model;

import java.time.Instant;

/** One row of {@code halo_asset_link}: which Halo asset stands for which CloudStack resource under which client. */
public class AssetLink {
    public static final String PENDING = "pending";
    public static final String ACTIVE = "active";
    public static final String INACTIVE = "inactive";
    public static final String CONFLICT = "conflict";
    public static final String ORPHANED = "orphaned";

    public long id;
    public String uuid;
    public String resourceType;
    public String resourceUuid;
    public String resourceName;
    public Long mappingId;
    public long clientId;
    public Long siteId;
    public Long haloAssetId;
    public String state = PENDING;
    public boolean dirty;
    public String dirtyReason;
    public String lastHash;
    public Instant lastSynced;
    public String lastError;
    public long domainId;
    public long accountId;
    public Instant created;
    public Instant deactivated;

    /** True while the link stands for a Halo asset that should exist and be active. */
    public boolean isLive() {
        return PENDING.equals(state) || ACTIVE.equals(state);
    }
}
