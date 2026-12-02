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

import java.time.Instant;

/** One row of {@code rl_report} (DESIGN 3.7). Never edited after it is written, except the Halo note columns. */
public class ReportRow {
    public static final String RUN = "run";
    public static final String MONTHLY = "monthly";

    /** Halo note states. {@code none}: nothing is due. {@code dry_run}: the text was recorded and nothing was sent. */
    public static final String HALO_NONE = "none";
    public static final String HALO_DRY_RUN = "dry_run";
    public static final String HALO_SENT = "sent";
    public static final String HALO_FAILED = "failed";
    public static final String HALO_OFF = "off";

    public long id;
    public String uuid;
    public String kind;
    public long domainId;
    public Long haloClientId;
    public Long jobId;
    public Long runId;
    public String runUuid;
    /** Calendar month in AWST, {@code YYYY-MM}. */
    public String period;
    public String name;
    /** {@code run} (written when a run finished), {@code manual} (generateRecoveryLabReport) or {@code schedule} (the monthly timer). */
    public String triggerKind = "run";
    public String result;
    public String summary;
    public String objectKey;
    public String evidenceId;
    public String storeDetail;
    public String sha256;
    public long size;
    /** The HTML. Not selected by the list query. */
    public String body;
    public String schedKey;
    public Instant generated;
    public Long createdBy;
    public String haloNoteState = HALO_NONE;
    public String haloNoteDetail;
    public String haloNoteText;
    public String haloDedupe;
    public Long haloTicketId;
    public Instant haloSent;
}
