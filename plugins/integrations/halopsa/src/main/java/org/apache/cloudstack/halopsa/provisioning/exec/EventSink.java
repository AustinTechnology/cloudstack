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

/** Records a CloudStack event for a billable or disruptive step. */
public interface EventSink {
    String STEP = "HALO.ORDER.STEP";
    String PLAN = "HALO.ORDER.PLAN";
    String APPROVE = "HALO.ORDER.APPROVE";
    String RETRY = "HALO.ORDER.RETRY";
    String ROLLBACK = "HALO.ORDER.ROLLBACK";
    String CANCEL = "HALO.ORDER.CANCEL";

    /** @param userId the administrator behind the step, or {@code null} for the plugin's own executor (recorded as the system user) */
    void event(String type, String description, Long userId);
}
