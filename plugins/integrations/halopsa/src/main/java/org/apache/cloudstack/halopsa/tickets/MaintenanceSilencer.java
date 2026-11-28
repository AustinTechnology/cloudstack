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
package org.apache.cloudstack.halopsa.tickets;

import java.time.Instant;

import org.apache.cloudstack.halopsa.spi.AlertSilencer;
import org.apache.cloudstack.halopsa.tickets.source.MaintenanceJdbc;

/** A global maintenance window silences the plugin's own type 121 alerts too. */
public class MaintenanceSilencer implements AlertSilencer {
    @Override
    public boolean isSilenced(String key) {
        try {
            return MaintenanceJdbc.globalActive(Instant.now());
        } catch (RuntimeException e) {
            return false;
        }
    }
}
