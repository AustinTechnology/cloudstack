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
package org.apache.cloudstack.halopsa.billing;

import org.apache.cloudstack.halopsa.core.HaloDb;
import org.apache.cloudstack.halopsa.spi.MappingUsageChecker;

/** Vetoes voiding a mapping row that an applied billing line used (DESIGN mapping rule 1). */
public class BillingMappingUsageChecker implements MappingUsageChecker {

    @Override
    public boolean isUsedByAppliedBilling(long mappingId) {
        return HaloDb.queryOne("SELECT 1 AS x FROM cloud.halo_billing_detail d WHERE d.mapping_id = ? AND EXISTS (SELECT 1 FROM cloud.halo_billing_line l WHERE l.run_id = d.run_id "
                + "AND l.halo_client_id = d.halo_client_id AND l.state = 'applied') LIMIT 1", mappingId) != null;
    }
}
