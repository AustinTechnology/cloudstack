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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** One dated assignment (DESIGN 5.1): a declaration (reason {@code declared}), an exemption (any other reason) or a directory-count override. */
public final class Assignment {
    public static final String DECLARED = "declared";
    public static final Set<String> REASONS = new HashSet<>(Arrays.asList(DECLARED, "byol_lm", "byol_fvb", "bundled", "internal", "eval", "other"));

    public long id;
    public String uuid;
    public String productKey;
    public String scope;
    public Long vmId;
    public long domainId;
    public BigDecimal quantity;
    public boolean report = true;
    public boolean bill = true;
    public String reason = DECLARED;
    public String agreementRef;
    public LocalDate saEndDate;
    public String note;
    public LocalDate validFrom;
    public LocalDate validTo;
    public Instant created;
    public Long createdBy;
    public Long endedBy;
    public Instant removed;

    public boolean declaration() {
        return DECLARED.equals(reason);
    }

    /** True when the row applies on the day. An exemption stops applying from its SA end date. */
    public boolean inForceOn(LocalDate day) {
        if (removed != null || day.isBefore(validFrom) || (validTo != null && !day.isBefore(validTo))) {
            return false;
        }
        return declaration() || saEndDate == null || !day.isAfter(saEndDate);
    }
}
