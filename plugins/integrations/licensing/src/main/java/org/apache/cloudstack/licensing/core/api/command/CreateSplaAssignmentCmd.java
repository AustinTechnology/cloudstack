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
import org.apache.cloudstack.licensing.core.api.response.SplaAssignmentResponse;

@APICommand(name = "createSplaAssignment", description = "Declares a product on a VM or domain, or exempts one, from a GMT day", responseObject = SplaAssignmentResponse.class, requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateSplaAssignmentCmd extends BaseCmd {

    @Inject
    private LicensingService service;

    @Parameter(name = "productkey", type = CommandType.STRING, required = true, description = "Product key")
    private String productKey;

    @Parameter(name = "scope", type = CommandType.STRING, required = true, description = "vm or domain")
    private String scope;

    @Parameter(name = "vmid", type = CommandType.STRING, required = false, description = "VM ID (scope vm)")
    private String vmId;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain ID (scope domain)")
    private String domainId;

    @Parameter(name = "quantity", type = CommandType.STRING, required = false, description = "Quantity: cores for a domain-wide core declaration, users for a SAL or an override")
    private String quantity;

    @Parameter(name = "reason", type = CommandType.STRING, required = false, description = "declared (default), byol_lm, byol_fvb, bundled, internal, eval or other")
    private String reason;

    @Parameter(name = "report", type = CommandType.BOOLEAN, required = false, description = "Counts in the SPLA report")
    private Boolean report;

    @Parameter(name = "bill", type = CommandType.BOOLEAN, required = false, description = "Fed to billing")
    private Boolean bill;

    @Parameter(name = "agreementref", type = CommandType.STRING, required = false, description = "Agreement reference", length = 128)
    private String agreementRef;

    @Parameter(name = "saenddate", type = CommandType.STRING, required = false, description = "Software Assurance end day, yyyy-MM-dd")
    private String saEndDate;

    @Parameter(name = "note", type = CommandType.STRING, required = false, description = "Note (required for other and for an override)", length = 512)
    private String note;

    @Parameter(name = "validfrom", type = CommandType.STRING, required = false, description = "First GMT day, default today")
    private String validFrom;

    @Parameter(name = "validto", type = CommandType.STRING, required = false, description = "First GMT day it no longer applies")
    private String validTo;

    private java.util.Map<String, String> spec() {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        if (productKey != null) {
            m.put("productkey", String.valueOf(productKey));
        }
        if (scope != null) {
            m.put("scope", String.valueOf(scope));
        }
        if (vmId != null) {
            m.put("vmid", String.valueOf(vmId));
        }
        if (domainId != null) {
            m.put("domainid", String.valueOf(domainId));
        }
        if (quantity != null) {
            m.put("quantity", String.valueOf(quantity));
        }
        if (reason != null) {
            m.put("reason", String.valueOf(reason));
        }
        if (report != null) {
            m.put("report", String.valueOf(report));
        }
        if (bill != null) {
            m.put("bill", String.valueOf(bill));
        }
        if (agreementRef != null) {
            m.put("agreementref", String.valueOf(agreementRef));
        }
        if (saEndDate != null) {
            m.put("saenddate", String.valueOf(saEndDate));
        }
        if (note != null) {
            m.put("note", String.valueOf(note));
        }
        if (validFrom != null) {
            m.put("validfrom", String.valueOf(validFrom));
        }
        if (validTo != null) {
            m.put("validto", String.valueOf(validTo));
        }
        return m;
    }

    @Override
    public void execute() {
        SplaAssignmentResponse r = service.createAssignment(spec());
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
