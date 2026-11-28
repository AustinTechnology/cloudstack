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
package org.apache.cloudstack.halopsa.core.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.halopsa.core.HaloPsaCoreService;
import org.apache.cloudstack.halopsa.core.api.response.HaloMappingResponse;

@APICommand(name = "createHaloCustomerMapping", description = "Maps a domain, project or virtual machine to a Halo client from a start date. Changes future billing: needs confirmation in the UI.", responseObject = HaloMappingResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class CreateHaloCustomerMappingCmd extends BaseCmd {

    @Inject
    private HaloPsaCoreService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain id (domain mapping)")
    private String domainId;

    @Parameter(name = "projectid", type = CommandType.STRING, required = false, description = "Project id (project mapping)")
    private String projectId;

    @Parameter(name = "resourcetype", type = CommandType.STRING, required = false, description = "Resource type for a resource mapping (VirtualMachine)")
    private String resourceType;

    @Parameter(name = "resourceid", type = CommandType.STRING, required = false, description = "Virtual machine id (resource mapping)")
    private String resourceId;

    @Parameter(name = "haloclientid", type = CommandType.LONG, required = true, description = "Halo client id (the stable customer key)")
    private Long haloClientId;

    @Parameter(name = "serviceclass", type = CommandType.STRING, required = false, description = "customer (default), managed-service or internal")
    private String serviceClass;

    @Parameter(name = "billable", type = CommandType.BOOLEAN, required = false, description = "Whether usage is billed (default true)")
    private Boolean billable;

    @Parameter(name = "halositeid", type = CommandType.LONG, required = false, description = "Pinned Halo site id")
    private Long haloSiteId;

    @Parameter(name = "halorecurringinvoiceid", type = CommandType.LONG, required = false, description = "Pinned Halo recurring invoice id")
    private Long haloRecurringInvoiceId;

    @Parameter(name = "validfrom", type = CommandType.STRING, required = false, description = "Start, yyyy-MM-dd (00:00 AWST, Perth) or an ISO instant (default now)")
    private String validFrom;

    @Parameter(name = "validto", type = CommandType.STRING, required = false, description = "End (exclusive); empty = open")
    private String validTo;

    @Parameter(name = "note", type = CommandType.STRING, required = false, description = "Note", length = 1000)
    private String note;

    @Override
    public void execute() {
        HaloMappingResponse r = service.createMapping(domainId, projectId, resourceType, resourceId, haloClientId, serviceClass, billable, haloSiteId, haloRecurringInvoiceId, validFrom, validTo, note);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
