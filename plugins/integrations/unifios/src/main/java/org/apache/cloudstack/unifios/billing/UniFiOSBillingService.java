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
package org.apache.cloudstack.unifios.billing;

import java.time.LocalDate;
import java.util.List;

import org.apache.cloudstack.unifios.api.response.UniFiOSBillingUsageResponse;

import com.cloud.utils.component.PluggableService;

/** Command 19 and the registration of the meter source (DESIGN 8, 10.2). */
public interface UniFiOSBillingService extends PluggableService {

    /**
     * The rows {@code read()} would give HaloPSA for {@code [from, to)} (UTC days, {@code to} exclusive), with the HaloPSA mapping of each domain and the
     * reasons the period is not ready, without recording anything.
     */
    List<UniFiOSBillingUsageResponse> listUsage(LocalDate from, LocalDate to);
}
