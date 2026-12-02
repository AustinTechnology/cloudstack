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
package org.apache.cloudstack.recoverylabs.engine;

import java.time.Duration;
import java.time.Instant;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.Result;

/**
 * When a run's evidence expires (DESIGN 7.4, rev 2 note 2). The evidence lane's purge job calls this; the rule lives in core so reports and
 * evidence agree.
 *
 * <p><b>Reports never pin artefacts.</b> A report carries the artefact hashes and keys, and its own retention applies to the report row only. Once a
 * run's artefacts are purged the report still verifies the chain by hash, but its images and file proofs are gone. Without this rule a 400-day
 * report retention would make the 90-day run retention meaningless.
 */
public final class RetentionPolicy {
    private RetentionPolicy() {
    }

    /**
     * @param jobOverrideDays the job's own {@code retention_days}, or null
     * @return the instant after which the run's artefacts may be purged
     */
    public static Instant expiry(Instant runEnded, Result result, int passedDays, int failedDays, Integer jobOverrideDays) {
        boolean failed = result == Result.NOT_VERIFIED || result == Result.ERROR;
        int days = failed ? failedDays : passedDays;
        if (jobOverrideDays != null && jobOverrideDays > 0) {
            days = failed ? Math.max(days, jobOverrideDays) : jobOverrideDays;
        }
        return runEnded.plus(Duration.ofDays(days));
    }
}
