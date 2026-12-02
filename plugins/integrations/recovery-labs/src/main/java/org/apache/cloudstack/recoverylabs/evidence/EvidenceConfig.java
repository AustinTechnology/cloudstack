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
package org.apache.cloudstack.recoverylabs.evidence;

import org.apache.cloudstack.framework.config.ConfigKey;

/**
 * The evidence lane's ConfigKeys (DESIGN 2.3): how long evidence is kept and where. Retention is per domain when the admin sets it there. The
 * rule that combines the periods with a run's result is {@code engine.RetentionPolicy}, which core owns, so reports and evidence agree.
 */
public final class EvidenceConfig {
    private static final String CATEGORY = "Advanced";

    public static final ConfigKey<Integer> RetentionRunDays = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.retention.run.days", "90",
            "Days a passed run's evidence (screenshots, file proofs, manifest) is kept after the run ended. A report never extends this.", true,
            ConfigKey.Scope.Domain);
    public static final ConfigKey<Integer> RetentionFailedDays = new ConfigKey<>(CATEGORY, Integer.class, "recoverylabs.retention.failed.days", "400",
            "Days the evidence of a run that was Not verified or ended in Error is kept after the run ended.", true, ConfigKey.Scope.Domain);
    public static final ConfigKey<String> Bucket = new ConfigKey<>(CATEGORY, String.class, "recoverylabs.evidence.bucket", "recoverylabs-evidence",
            "Name of the private bucket on Ceph RGW that holds the evidence and the reports. The endpoint and keys are set with updateRecoveryLabEvidenceStore.",
            true);

    private EvidenceConfig() {
    }

    public static ConfigKey<?>[] all() {
        return new ConfigKey<?>[] {RetentionRunDays, RetentionFailedDays, Bucket};
    }
}
