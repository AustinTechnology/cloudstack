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
import java.util.List;

/** Persistence of {@code rl_report}. {@link JdbcReportStore} is the production implementation; the engine is tested against an in-memory copy. */
public interface ReportStore {
    /** Inserts the row and sets its id. Returns false, and writes nothing, when {@code schedKey} is already taken. */
    boolean insert(ReportRow r);

    /** The row without its body, or null. */
    ReportRow find(long id);

    ReportRow findByUuid(String uuid);

    /** The body of a report, or null. */
    String body(long id);

    /** Newest first, without bodies. Null filters match everything. */
    List<ReportRow> list(Long domainId, String runUuid, String kind, String period, int limit);

    boolean scheduledExists(String schedKey);

    /** True when an earlier failed run report of the job already has a Halo note (sent or recorded in a dry run) under this dedupe key. */
    boolean failureNoted(long jobId, String dedupe);

    /** Writes the Halo note columns of one report. */
    void saveHalo(ReportRow r);

    /** Reports generated before the cutoff, oldest first, without bodies. */
    List<ReportRow> older(Instant cutoff, int limit);

    void delete(long id);
}
