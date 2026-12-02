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
package org.apache.cloudstack.recoverylabs.evidence.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.recoverylabs.evidence.EvidenceService;
import org.apache.cloudstack.recoverylabs.evidence.api.response.RecoveryLabEvidenceStoreResponse;

@APICommand(name = "updateRecoveryLabEvidenceStore", description = "Sets the evidence store endpoint and keys. The keys are encrypted and write-only; leave one out to keep the stored value.", responseObject = RecoveryLabEvidenceStoreResponse.class,
        requestHasSensitiveInfo = true, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateRecoveryLabEvidenceStoreCmd extends BaseCmd {

    @Inject
    private EvidenceService service;

    @Parameter(name = "endpoint", type = CommandType.STRING, required = false, description = "RGW endpoint, for example https://rgw.example:443")
    private String endpoint;

    @Parameter(name = "publicendpoint", type = CommandType.STRING, required = false, description = "Public RGW endpoint for presigned downloads; an empty value clears it and downloads are streamed")
    private String publicendpoint;

    @Parameter(name = "region", type = CommandType.STRING, required = false, description = "Signing region (default us-east-1)")
    private String region;

    @Parameter(name = "validatessl", type = CommandType.BOOLEAN, required = false, description = "Validate the endpoint certificate")
    private Boolean validatessl;

    @Parameter(name = "accesskey", type = CommandType.STRING, required = false, description = "RGW access key (stored encrypted, never returned)")
    private String accesskey;

    @Parameter(name = "secretkey", type = CommandType.STRING, required = false, description = "RGW secret key (stored encrypted, never returned)")
    private String secretkey;

    @Override
    public void execute() {
        RecoveryLabEvidenceStoreResponse r = service.updateStore(endpoint, publicendpoint, region, validatessl, accesskey, secretkey);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
