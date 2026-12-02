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

import java.util.List;

import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportDownloadResponse;
import org.apache.cloudstack.recoverylabs.reports.api.response.RecoveryLabReportResponse;

/** What the four report commands call (DESIGN 12.1 #49-52). */
public interface ReportService {
    List<RecoveryLabReportResponse> listReports(String id, String runId, String kind, Long domainId, String period);

    /** A run report when {@code runId} is given, else the monthly report of {@code domainId} for {@code period} (default last month). */
    RecoveryLabReportResponse generate(String runId, Long domainId, String period);

    RecoveryLabReportDownloadResponse download(String id);

    RecoveryLabReportResponse sendToHalo(String id);
}
