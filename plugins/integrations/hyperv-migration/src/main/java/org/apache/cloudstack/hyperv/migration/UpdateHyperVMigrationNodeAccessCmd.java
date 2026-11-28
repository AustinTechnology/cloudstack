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

@APICommand(name = "updateHyperVMigrationNodeAccess", description = "Update target node access", responseObject = NodeResponse.class,
        authorized = {RoleType.Admin}, requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0")
public class UpdateHyperVMigrationNodeAccessCmd extends BaseCmd {
    @Inject private NodeCatalog catalog;
    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "Source id")
    private String id;
    @Parameter(name = "cluster", type = CommandType.STRING, required = true, description = "Node access cluster")
    private String cluster;
    @Parameter(name = "sshuser", type = CommandType.STRING, required = true, description = "Node access sshuser")
    private String sshuser;
    @Parameter(name = "enginesha256", type = CommandType.STRING, required = true, description = "Node access enginesha256")
    private String enginesha256;
    @Parameter(name = "publickey", type = CommandType.STRING, required = true, length = 8192, description = "Node access publickey")
    private String publickey;
    @Parameter(name = "hostpins", type = CommandType.STRING, required = true, length = 262144, description = "Node access hostpins")
    private String hostpins;
    @Parameter(name = "managementips", type = CommandType.STRING, required = true, length = 1024, description = "Node access managementips")
    private String managementips;
    @Override
    public long getEntityOwnerId() { return CallContext.current().getCallingAccount().getId(); }

    @Override
    public void execute() {
        NodeResponse result = catalog.save(false, id, cluster, sshuser, enginesha256, publickey, hostpins, managementips);
        result.setResponseName(getCommandName());
        setResponseObject(result);
    }
}
