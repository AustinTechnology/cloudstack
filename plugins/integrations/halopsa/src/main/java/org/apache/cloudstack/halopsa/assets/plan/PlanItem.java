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
package org.apache.cloudstack.halopsa.assets.plan;

/** One line of the sync plan: what the assets sync would do (or did) for one resource. */
public class PlanItem {
    public enum Action {
        CREATE, UPDATE, INACTIVATE, NO_CHANGE, SKIP_INTERNAL, SKIP_UNMAPPED, CONFLICT, ORPHANED, DEFERRED;

        /** True for the actions that write to Halo. */
        public boolean writes() {
            return this == CREATE || this == UPDATE || this == INACTIVATE;
        }
    }

    public Action action;
    public String resourceType;
    public String resourceUuid;
    public String resourceName;
    public long domainId;
    public long accountId;
    public Long clientId;
    public Long siteId;
    public Long haloAssetId;
    public Long linkId;
    public Long mappingId;
    public String serviceClass;
    /** Why the action was chosen, for example the attribute that drifted. */
    public String reason;
    /** Set when the action cannot be applied yet (for example the Halo asset type is not configured). */
    public String blocked;
    public String payload;
    public String hash;
    /** Filled by apply: the outbox state and summary. */
    public String outboxState;
    public Long outboxId;
    public String outcome;

    public PlanItem(Action action, String resourceType, String resourceUuid, String resourceName) {
        this.action = action;
        this.resourceType = resourceType;
        this.resourceUuid = resourceUuid;
        this.resourceName = resourceName;
    }

    @Override
    public String toString() {
        return action + " " + resourceType + ":" + resourceUuid + " (" + resourceName + ")" + (reason == null ? "" : " - " + reason);
    }
}
