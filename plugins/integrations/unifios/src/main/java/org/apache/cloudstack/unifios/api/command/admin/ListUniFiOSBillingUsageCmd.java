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
package org.apache.cloudstack.unifios.api.command.admin;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseListCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.ListResponse;
import org.apache.cloudstack.unifios.api.response.UniFiOSBillingUsageResponse;
import org.apache.cloudstack.unifios.billing.UniFiOSBillingService;

import com.cloud.exception.InvalidParameterValueException;

@APICommand(name = "listUniFiOSBillingUsage", description = "The UniFi OS controller billing rows for a period, as the HaloPSA meter source would supply them, with each domain's HaloPSA mapping. Records nothing.",
        responseObject = UniFiOSBillingUsageResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin})
public class ListUniFiOSBillingUsageCmd extends BaseListCmd {

    @Inject
    private UniFiOSBillingService service;

    @Parameter(name = "period", type = CommandType.STRING, required = false, description = "Month, yyyy-MM (UTC). Default: the last full month", length = 7)
    private String period;

    @Parameter(name = "startdate", type = CommandType.STRING, required = false, description = "First day, yyyy-MM-dd (UTC). With enddate, replaces period", length = 10)
    private String startDate;

    @Parameter(name = "enddate", type = CommandType.STRING, required = false, description = "Day after the last day, yyyy-MM-dd (UTC, exclusive)", length = 10)
    private String endDate;

    /** The period as [from, to) days. */
    public LocalDate[] range() {
        try {
            if (startDate != null || endDate != null) {
                if (startDate == null || endDate == null) {
                    throw new InvalidParameterValueException("startdate and enddate go together");
                }
                LocalDate f = LocalDate.parse(startDate);
                LocalDate t = LocalDate.parse(endDate);
                if (!t.isAfter(f)) {
                    throw new InvalidParameterValueException("enddate must be after startdate");
                }
                return new LocalDate[] {f, t};
            }
            YearMonth m = period == null ? YearMonth.now(ZoneOffset.UTC).minusMonths(1) : YearMonth.parse(period);
            return new LocalDate[] {m.atDay(1), m.plusMonths(1).atDay(1)};
        } catch (DateTimeParseException e) {
            throw new InvalidParameterValueException("Cannot read the period: " + e.getParsedString());
        }
    }

    @Override
    public void execute() {
        LocalDate[] r = range();
        List<UniFiOSBillingUsageResponse> all = service.listUsage(r[0], r[1]);
        ListResponse<UniFiOSBillingUsageResponse> out = new ListResponse<>();
        out.setResponses(all, all.size());
        out.setResponseName(getCommandName());
        setResponseObject(out);
    }
}
