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
package org.apache.cloudstack.voice.ordering.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.voice.core.api.command.VoiceListCmd;
import org.apache.cloudstack.voice.ordering.OrderingService;
import org.apache.cloudstack.voice.ordering.api.response.VoiceSuburbResponse;

@APICommand(name = "listVoiceSuburbs", description = "Suburbs the carrier can allocate numbers in (search by name or postcode)", responseObject = VoiceSuburbResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class ListVoiceSuburbsCmd extends VoiceListCmd {

    @Inject
    private OrderingService service;

    @Parameter(name = "term", type = CommandType.STRING, required = true, description = "Start of a suburb name or a postcode (at least 2 characters)")
    private String term;

    @Parameter(name = "providerid", type = CommandType.STRING, required = false, description = "ID of the provider (default the first enabled)")
    private String providerid;

    @Override
    public void execute() {
        respond(service.listSuburbs(term, providerid));
    }
}
