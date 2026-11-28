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
package org.apache.cloudstack.halopsa.spi;

/** CloudStack alerts of type 121 {@code ALERT.HALOPSA}. Transition-only, and never on the first evaluation after a restart. */
public interface HaloAlerts {
    enum State { OK, FAULT }

    /**
     * Records the state of {@code key}. The first call for a key after start only stores the state. A later change to {@code FAULT} raises
     * {@code subject}/{@code body}; a change back to {@code OK} raises a "recovered" alert. Silenced while an {@link AlertSilencer} says so.
     */
    void raiseOnTransition(String key, State newState, String subject, String body);
}
