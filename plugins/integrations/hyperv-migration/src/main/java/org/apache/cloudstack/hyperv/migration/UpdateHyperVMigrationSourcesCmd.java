// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.api.Parameter;

@APICommand(name = "updateHyperVMigrationSources", description = "Update enrolled Hyper-V sources", responseObject = SourceResponse.class,
        authorized = {RoleType.Admin}, requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0")
public class UpdateHyperVMigrationSourcesCmd extends BaseCmd {
    @Inject private SourceCatalog catalog;
    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "Source id")
    private String id;
    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Source name")
    private String name;
    @Parameter(name = "hosts", type = CommandType.LIST, collectionType = CommandType.STRING, required = true, description = "Source hosts")
    private java.util.List<String> hosts;
    @Parameter(name = "transport", type = CommandType.STRING, required = true, description = "Source transport")
    private String transport;
    @Parameter(name = "trustprofile", type = CommandType.STRING, required = true, description = "Source trustprofile")
    private String trustprofile;
    @Parameter(name = "clusterid", type = CommandType.STRING, description = "Optional external source cluster UUID")
    private String clusterid;
    @Override
    public long getEntityOwnerId() { return CallContext.current().getCallingAccount().getId(); }

    @Override
    public void execute() {
        SourceResponse result = catalog.save(false, id, name, hosts, transport, trustprofile, clusterid);
        result.setResponseName(getCommandName());
        setResponseObject(result);
    }
}
