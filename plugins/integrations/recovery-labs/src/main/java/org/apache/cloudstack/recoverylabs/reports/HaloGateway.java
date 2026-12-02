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

import org.apache.cloudstack.halopsa.spi.Mode;
import org.apache.cloudstack.halopsa.spi.TicketIntent;
import org.apache.cloudstack.halopsa.spi.TicketRef;

/** The reports lane's only way to Halo: one seam over HaloPSA's ticket service, so the engine is tested without HaloPSA. */
public interface HaloGateway {
    /** The lower of {@code recoverylabs.halo.mode} and HaloPSA's tickets mode; OFF when HaloPSA is not there. */
    Mode effectiveMode();

    /** Why a live send cannot happen (HaloPSA missing or only its no-op ticket service), or null. */
    String unavailable();

    TicketRef openOrCorrelate(TicketIntent intent);

    /** A private note: never visible to the customer. */
    void addNote(TicketRef ref, String note);
}
