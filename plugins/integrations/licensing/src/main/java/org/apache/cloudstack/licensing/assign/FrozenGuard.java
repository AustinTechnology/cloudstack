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
package org.apache.cloudstack.licensing.assign;

import java.time.LocalDate;
import java.time.ZoneOffset;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.licensing.spi.LicensingProviders;

/** The frozen-boundary guard (DESIGN 5.1): nothing may start, end or change on a day inside a final period. The refusal names the period. */
public class FrozenGuard {
    @Inject
    private LicensingProviders providers;

    public LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    /** Refuses when any day from {@code from} up to {@code toInclusive} (capped at today) is frozen. A null {@code toInclusive} means open-ended. */
    public void requireOpen(LocalDate from, LocalDate toInclusive, String what) {
        LocalDate last = today();
        if (toInclusive != null && toInclusive.isBefore(last)) {
            last = toInclusive;
        }
        for (LocalDate d = from; !d.isAfter(last); d = d.plusDays(1)) {
            String period = providers.frozenPeriodFor(d);
            if (period != null) {
                throw new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR,
                        what + " would change " + d + ", which is inside the final period " + period + ". Record a correction in the next period instead.");
            }
        }
    }
}
