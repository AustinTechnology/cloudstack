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
import org.apache.cloudstack.halopsa.core.api.response.HaloMappingImportResponse;

@APICommand(name = "importHaloCustomerMappings", description = "Imports mapping rows taken from CUSTOMER-MAPPING.md (JSON array). Dry-run by default: the report shows one outcome per row.", responseObject = HaloMappingImportResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ImportHaloCustomerMappingsCmd extends BaseCmd {

    @Inject
    private HaloPsaCoreService service;

    @Parameter(name = "rows", type = CommandType.STRING, required = true, description = "JSON array of mapping rows (see tools/mapping_md_to_json.py)", length = 2000000)
    private String rows;

    @Parameter(name = "dryrun", type = CommandType.BOOLEAN, required = false, description = "Report only, write nothing (default true)")
    private Boolean dryRun;

    @Override
    public void execute() {
        HaloMappingImportResponse r = service.importMappings(rows, dryRun == null || dryRun);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
