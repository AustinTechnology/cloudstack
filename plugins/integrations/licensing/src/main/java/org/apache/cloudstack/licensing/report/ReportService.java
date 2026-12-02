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
package org.apache.cloudstack.licensing.report;

import java.util.List;

import org.apache.cloudstack.licensing.report.api.response.SplaAdjustmentResponse;
import org.apache.cloudstack.licensing.report.api.response.SplaReportExportResponse;
import org.apache.cloudstack.licensing.report.api.response.SplaReportLineResponse;
import org.apache.cloudstack.licensing.report.api.response.SplaReportResponse;

public interface ReportService {
    List<SplaReportResponse> listReports(String id, String period, String state);

    SplaReportResponse generate(String period);

    SplaReportResponse finalise(String id);

    List<SplaReportLineResponse> listLines(String id, String section, String productKey);

    SplaReportExportResponse export(String id, String format);

    SplaAdjustmentResponse createAdjustment(String period, String adjustsPeriod, String productKey, String domainId, String quantity, String reason);
}
