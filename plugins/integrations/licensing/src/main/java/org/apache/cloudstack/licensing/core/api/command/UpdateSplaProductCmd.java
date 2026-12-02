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
package org.apache.cloudstack.licensing.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.licensing.core.LicensingService;
import org.apache.cloudstack.licensing.core.api.response.SplaProductResponse;

@APICommand(name = "updateSplaProduct", description = "Changes a licence product: name and reseller texts in place, any counting column as a new version from validfrom (default tomorrow)", responseObject = SplaProductResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateSplaProductCmd extends BaseCmd {

    @Inject
    private LicensingService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the latest version of the product")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Product name")
    private String name;

    @Parameter(name = "family", type = CommandType.STRING, required = false, description = "windows, sql, rds, office or app")
    private String family;

    @Parameter(name = "splapartnumber", type = CommandType.STRING, required = false, description = "Reseller part number")
    private String splaPartNumber;

    @Parameter(name = "spladescription", type = CommandType.STRING, required = false, description = "Reseller description")
    private String splaDescription;

    @Parameter(name = "unit", type = CommandType.STRING, required = false, description = "core, user, processor or vm")
    private String unit;

    @Parameter(name = "basis", type = CommandType.STRING, required = false, description = "vm_vcpu, host_core, user_count or declared_qty")
    private String basis;

    @Parameter(name = "assignscope", type = CommandType.STRING, required = false, description = "Comma list of os_class:<class>, vm, domain, directory")
    private String assignScope;

    @Parameter(name = "edition", type = CommandType.STRING, required = false, description = "Windows host edition: std or dc")
    private String edition;

    @Parameter(name = "minpervm", type = CommandType.STRING, required = false, description = "Minimum per VM")
    private String minPerVm;

    @Parameter(name = "minperprocessor", type = CommandType.STRING, required = false, description = "Minimum per processor")
    private String minPerProcessor;

    @Parameter(name = "minperhost", type = CommandType.STRING, required = false, description = "Minimum per host")
    private String minPerHost;

    @Parameter(name = "packsize", type = CommandType.STRING, required = false, description = "Pack size")
    private String packSize;

    @Parameter(name = "osespersset", type = CommandType.STRING, required = false, description = "OSEs per licence set")
    private String osesPerSet;

    @Parameter(name = "vmstatebasis", type = CommandType.STRING, required = false, description = "allocated or running")
    private String vmStateBasis;

    @Parameter(name = "dayweighting", type = CommandType.STRING, required = false, description = "none or hours")
    private String dayWeighting;

    @Parameter(name = "reportbasis", type = CommandType.STRING, required = false, description = "any_day, last_day, peak or average")
    private String reportBasis;

    @Parameter(name = "billingbasis", type = CommandType.STRING, required = false, description = "any_day, last_day, peak or average; empty = not billable")
    private String billingBasis;

    @Parameter(name = "implieskey", type = CommandType.STRING, required = false, description = "Product whose quantity this one implies a minimum of")
    private String impliesKey;

    @Parameter(name = "reportable", type = CommandType.BOOLEAN, required = false, description = "Counted in the SPLA report")
    private Boolean reportable;

    @Parameter(name = "billable", type = CommandType.BOOLEAN, required = false, description = "Fed to Halo billing")
    private Boolean billable;

    @Parameter(name = "meterkey", type = CommandType.STRING, required = false, description = "Halo meter key")
    private String meterKey;

    @Parameter(name = "meterdivisor", type = CommandType.STRING, required = false, description = "Divisor applied to the meter quantity")
    private String meterDivisor;

    @Parameter(name = "validfrom", type = CommandType.STRING, required = false, description = "GMT day, yyyy-MM-dd")
    private String validFrom;

    private java.util.Map<String, String> spec() {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        if (name != null) {
            m.put("name", String.valueOf(name));
        }
        if (family != null) {
            m.put("family", String.valueOf(family));
        }
        if (splaPartNumber != null) {
            m.put("splapartnumber", String.valueOf(splaPartNumber));
        }
        if (splaDescription != null) {
            m.put("spladescription", String.valueOf(splaDescription));
        }
        if (unit != null) {
            m.put("unit", String.valueOf(unit));
        }
        if (basis != null) {
            m.put("basis", String.valueOf(basis));
        }
        if (assignScope != null) {
            m.put("assignscope", String.valueOf(assignScope));
        }
        if (edition != null) {
            m.put("edition", String.valueOf(edition));
        }
        if (minPerVm != null) {
            m.put("minpervm", String.valueOf(minPerVm));
        }
        if (minPerProcessor != null) {
            m.put("minperprocessor", String.valueOf(minPerProcessor));
        }
        if (minPerHost != null) {
            m.put("minperhost", String.valueOf(minPerHost));
        }
        if (packSize != null) {
            m.put("packsize", String.valueOf(packSize));
        }
        if (osesPerSet != null) {
            m.put("osespersset", String.valueOf(osesPerSet));
        }
        if (vmStateBasis != null) {
            m.put("vmstatebasis", String.valueOf(vmStateBasis));
        }
        if (dayWeighting != null) {
            m.put("dayweighting", String.valueOf(dayWeighting));
        }
        if (reportBasis != null) {
            m.put("reportbasis", String.valueOf(reportBasis));
        }
        if (billingBasis != null) {
            m.put("billingbasis", String.valueOf(billingBasis));
        }
        if (impliesKey != null) {
            m.put("implieskey", String.valueOf(impliesKey));
        }
        if (reportable != null) {
            m.put("reportable", String.valueOf(reportable));
        }
        if (billable != null) {
            m.put("billable", String.valueOf(billable));
        }
        if (meterKey != null) {
            m.put("meterkey", String.valueOf(meterKey));
        }
        if (meterDivisor != null) {
            m.put("meterdivisor", String.valueOf(meterDivisor));
        }
        return m;
    }

    @Override
    public void execute() {
        SplaProductResponse r = service.updateProduct(id, spec(), validFrom);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
