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

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.api.response.IPAddressResponse;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.unifios.api.response.UniFiOSClusterResponse;
import org.apache.cloudstack.unifios.core.UniFiOSService;

@APICommand(name = "registerUniFiOSCluster", description = "Registers a CKS cluster as a UniFi OS cluster: bootstraps a scoped ServiceAccount with the CKS login, once", responseObject = UniFiOSClusterResponse.class, requestHasSensitiveInfo = false,
        responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin})
public class RegisterUniFiOSClusterCmd extends BaseCmd {

    @Inject
    private UniFiOSService service;

    @Parameter(name = "name", type = CommandType.STRING, required = true, description = "Name of the registration", length = 64)
    private String name;

    @Parameter(name = "kubernetesclusterid", type = CommandType.STRING, required = true, description = "ID of the Running Kubernetes cluster", length = 40)
    private String kubernetesClusterId;

    @Parameter(name = "ingressipaddressid", type = CommandType.UUID, entityType = IPAddressResponse.class, required = true, description = "Public IP of the ingress, in the cluster VPC")
    private Long ingressIpAddressId;

    @Parameter(name = "stunportstart", type = CommandType.INTEGER, required = true, description = "First UDP STUN port")
    private Integer stunPortStart;

    @Parameter(name = "stunportend", type = CommandType.INTEGER, required = true, description = "Last UDP STUN port")
    private Integer stunPortEnd;

    public String getName() {
        return name;
    }

    public String getKubernetesClusterId() {
        return kubernetesClusterId;
    }

    public Long getIngressIpAddressId() {
        return ingressIpAddressId;
    }

    public Integer getStunPortStart() {
        return stunPortStart;
    }

    public Integer getStunPortEnd() {
        return stunPortEnd;
    }

    @Override
    public void execute() {
        UniFiOSClusterResponse r = service.registerCluster(name, kubernetesClusterId, ingressIpAddressId, stunPortStart, stunPortEnd);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
