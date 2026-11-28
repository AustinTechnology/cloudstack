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
package org.apache.cloudstack.halopsa.provisioning.exec;

import org.apache.cloudstack.halopsa.provisioning.plan.OrderPlan;

/** What {@code approve} did: started the deployment, or only validated it (dry-run mode, {@code validateonly}). */
public class ApproveOutcome {
    public final boolean started;
    public final String message;
    public final OrderPlan plan;

    public ApproveOutcome(boolean started, String message, OrderPlan plan) {
        this.started = started;
        this.message = message;
        this.plan = plan;
    }
}
