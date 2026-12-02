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

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.apache.cloudstack.halopsa.billing.engine.Sku;
import org.junit.Test;

import com.cloud.exception.InvalidParameterValueException;

/** Which model and source go together: EXTERNAL takes priced or subscription (quantity-only), priced needs EXTERNAL, usage sources are unchanged. */
public class HaloBillingPairingTest {
    private static final String F = "{\"meter\":\"spla.windows.core\"}";

    private static void refused(Sku.Model m, Sku.Source s, String filter, String contains) {
        try {
            HaloBillingManagerImpl.checkExternalPairing(m, s, filter);
            fail("expected a refusal for " + m + "/" + s);
        } catch (InvalidParameterValueException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(contains));
        }
    }

    @Test
    public void externalAllowsPricedAndSubscriptionWithAMeter() {
        HaloBillingManagerImpl.checkExternalPairing(Sku.Model.PRICED, Sku.Source.EXTERNAL, F);
        HaloBillingManagerImpl.checkExternalPairing(Sku.Model.SUBSCRIPTION, Sku.Source.EXTERNAL, F);
    }

    @Test
    public void externalRefusesMeteredAndAMissingMeter() {
        refused(Sku.Model.METERED, Sku.Source.EXTERNAL, F, "priced");
        refused(Sku.Model.SUBSCRIPTION, Sku.Source.EXTERNAL, "{}", "names its meter");
    }

    @Test
    public void pricedStillNeedsExternalAndUsageSourcesAreUnchanged() {
        refused(Sku.Model.PRICED, Sku.Source.VCPU, null, "go together");
        HaloBillingManagerImpl.checkExternalPairing(Sku.Model.SUBSCRIPTION, Sku.Source.VCPU, null);
        HaloBillingManagerImpl.checkExternalPairing(Sku.Model.METERED, Sku.Source.BANDWIDTH_GB, null);
    }
}
