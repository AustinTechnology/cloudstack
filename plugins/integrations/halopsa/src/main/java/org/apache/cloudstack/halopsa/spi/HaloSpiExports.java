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

import java.util.List;

/**
 * The HaloPSA SPI beans other plugins call ({@link TicketLinks}, {@link FeatureModes}), made visible to them. HaloPSA's own beans live in the halopsa
 * module context, which a sibling module (Recovery Labs, {@code parent=api}) cannot see, so this holder is declared in the core context (like
 * {@link BillingMeterRegistry}) and HaloPSA fills it when its context starts. Empty when HaloPSA is not loaded. Found in the Recovery Labs L1: its
 * Halo notes always reported "HaloPSA is not installed".
 */
public class HaloSpiExports {
    private volatile TicketLinks ticketLinks;
    private volatile FeatureModes featureModes;

    /** Called by HaloPSA: the ticket service is the real one when the tickets lane is loaded, else the no-op default. */
    public void publish(List<TicketLinks> links, FeatureModes modes) {
        TicketLinks chosen = null;
        if (links != null) {
            for (TicketLinks l : links) {
                if (chosen == null || chosen.isDefault() && !l.isDefault()) {
                    chosen = l;
                }
            }
        }
        ticketLinks = chosen;
        featureModes = modes;
    }

    public TicketLinks ticketLinks() {
        return ticketLinks;
    }

    public FeatureModes featureModes() {
        return featureModes;
    }
}
