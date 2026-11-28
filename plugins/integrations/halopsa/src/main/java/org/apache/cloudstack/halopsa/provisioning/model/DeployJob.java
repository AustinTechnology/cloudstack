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
package org.apache.cloudstack.halopsa.provisioning.model;

import java.time.Instant;

/** A {@code halo_deploy_job} row: one idempotent step of an order. */
public class DeployJob {
    public static final String PENDING = "pending";
    public static final String RUNNING = "running";
    public static final String SUCCEEDED = "succeeded";
    public static final String FAILED = "failed";
    public static final String SKIPPED = "skipped";
    public static final String ROLLED_BACK = "rolled_back";

    public static final String CREATE_DOMAIN = "create_domain";
    public static final String CREATE_ACCOUNT = "create_account";
    public static final String CREATE_MAPPING = "create_mapping";
    public static final String SET_LIMITS = "set_limits";
    public static final String CREATE_NETWORK = "create_network";
    public static final String DEPLOY_VM = "deploy_vm";
    public static final String ENSURE_ASSET = "ensure_asset";
    public static final String TICKET_NOTE = "ticket_note";
    public static final String SO_STATUS = "so_status";

    public long id;
    public String uuid;
    public long orderId;
    public Long orderLineId;
    public int seq;
    public String step;
    public String naturalKey;
    public String paramsJson;
    public String state = PENDING;
    public Long asyncJobId;
    public String resultType;
    public String resultUuid;
    public int attempts;
    public String error;
    public Instant started;
    public Instant finished;

    /** True for the steps run after the resources exist (assets, order ticket, Halo status). */
    public boolean isWriteback() {
        return ENSURE_ASSET.equals(step) || TICKET_NOTE.equals(step) || SO_STATUS.equals(step) && naturalKey.endsWith(":ready");
    }

    public boolean isDone() {
        return SUCCEEDED.equals(state) || SKIPPED.equals(state) || ROLLED_BACK.equals(state);
    }
}
