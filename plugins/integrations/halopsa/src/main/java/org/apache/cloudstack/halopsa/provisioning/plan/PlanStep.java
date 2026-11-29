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
package org.apache.cloudstack.halopsa.provisioning.plan;

import java.util.LinkedHashMap;
import java.util.Map;

/** One step of a deploy plan; it becomes a {@code halo_deploy_job} row when the order is approved. */
public class PlanStep {
    public int seq;
    public String step;
    public String naturalKey;
    public Long lineId;
    public String summary;
    public Map<String, Object> params = new LinkedHashMap<>();

    public PlanStep() {
    }

    public PlanStep(int seq, String step, String naturalKey, Long lineId, String summary) {
        this.seq = seq;
        this.step = step;
        this.naturalKey = naturalKey;
        this.lineId = lineId;
        this.summary = summary;
    }

    public PlanStep with(String key, Object value) {
        if (value != null) {
            params.put(key, value);
        }
        return this;
    }
}
