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
package org.apache.cloudstack.recoverylabs.spi;

/**
 * Alert type 125, {@code ALERT.RECOVERY.LABS}. Transition-only: the previous state is kept in {@code rl_alert_state}, so the first evaluation of a
 * key alerts only when it is a fault, and an unchanged state never alerts (a restart cannot flood). The type must be listed in {@code alert.allowed.repetitive.types} by the release pre-step.
 */
public interface RlAlerts {
    enum State { OK, FAULT }

    void raiseOnTransition(String key, State newState, String subject, String body);

    /** An alert that is not a state change (an orphan found, a teardown that could not finish). */
    void raise(String subject, String body);
}
