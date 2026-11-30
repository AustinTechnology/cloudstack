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

import java.util.Collection;

/**
 * Where external sources register. The bean lives in CloudStack's core Spring context, so a source module (Voice, {@code parent=api}) can
 * register without HaloPSA being loaded, and HaloPSA finds the sources that did.
 */
public interface BillingMeterRegistry {
    /** Adds the source; a source with the same key replaces the earlier one. */
    void register(BillingMeterSource s);

    Collection<BillingMeterSource> sources();
}
