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
package org.apache.cloudstack.recoverylabs.reports;

import org.apache.cloudstack.halopsa.spi.Feature;
import org.apache.cloudstack.halopsa.spi.FeatureModes;
import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketLinks;
import org.apache.cloudstack.halopsa.spi.TicketRef;
import org.springframework.beans.factory.annotation.Autowired;

/** {@link HaloGateway} over HaloPSA's {@code TicketLinks} and {@code FeatureModes}. Both are optional: the module runs without HaloPSA (DESIGN 2.1). */
public class HaloGatewayImpl implements HaloGateway {
    @Autowired(required = false)
    private TicketLinks links;
    @Autowired(required = false)
    private FeatureModes modes;

    @Override
    public Mode effectiveMode() {
        Mode own = Mode.parse(ReportConfig.HaloMode.value(), Mode.DRYRUN);
        if (modes == null) {
            return Mode.OFF;
        }
        return Mode.lower(own, modes.modeFor(Feature.TICKETS));
    }

    @Override
    public String unavailable() {
        if (links == null || modes == null) {
            return "HaloPSA is not installed";
        }
        if (links.isDefault()) {
            return "HaloPSA has no ticket service configured";
        }
        return null;
    }

    @Override
    public TicketRef openOrCorrelate(TicketIntent intent) {
        return links.openOrCorrelate(intent);
    }

    @Override
    public void addNote(TicketRef ref, String note) {
        links.addNote(ref, note, false);
    }
}
