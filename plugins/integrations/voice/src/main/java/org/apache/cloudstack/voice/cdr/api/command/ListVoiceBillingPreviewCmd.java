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
package org.apache.cloudstack.voice.cdr.api.command;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.cdr.VoiceCdrService;
import org.apache.cloudstack.voice.cdr.api.response.VoiceBillingLineResponse;
import org.apache.cloudstack.voice.core.api.command.VoiceListCmd;

@APICommand(name = "listVoiceBillingPreview", description = "What Voice would give HaloPSA for a period: call charges, true-ups and DID lines per domain, and whether the period is ready. Writes nothing.", responseObject = VoiceBillingLineResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class ListVoiceBillingPreviewCmd extends VoiceListCmd {

    @Inject
    private VoiceCdrService service;

    @Parameter(name = "domainid", type = CommandType.STRING, required = false, description = "Domain (default the caller's; Root Admin default all)")
    private String domainId;

    @Parameter(name = "period", type = CommandType.STRING, required = false, description = "GMT month, yyyy-MM (default the current one)")
    private String period;

    @Override
    public void execute() {
        setResponseObject(service.listBillingPreview(domainId, period));
    }
}
