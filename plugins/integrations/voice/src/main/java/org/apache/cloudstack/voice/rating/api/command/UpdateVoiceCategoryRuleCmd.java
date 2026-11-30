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
package org.apache.cloudstack.voice.rating.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.voice.rating.VoiceRatingManager;
import org.apache.cloudstack.voice.rating.api.response.VoiceCategoryRuleResponse;

@APICommand(name = "updateVoiceCategoryRule", description = "Edits a category rule. A blank regex clears it", responseObject = VoiceCategoryRuleResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateVoiceCategoryRuleCmd extends BaseCmd {

    @Inject
    private VoiceRatingManager service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "ID of the rule")
    private String id;

    @Parameter(name = "priority", type = CommandType.INTEGER, required = false, description = "Lower runs first")
    private Integer priority;

    @Parameter(name = "direction", type = CommandType.STRING, required = false, description = "in or out; empty = both")
    private String direction;

    @Parameter(name = "rateplanregex", type = CommandType.STRING, required = false, description = "Regex on the OTW rateplan")
    private String rateplanRegex;

    @Parameter(name = "destinationregex", type = CommandType.STRING, required = false, description = "Regex on the destination")
    private String destinationRegex;

    @Parameter(name = "sourceregex", type = CommandType.STRING, required = false, description = "Regex on the source")
    private String sourceRegex;

    @Parameter(name = "category", type = CommandType.STRING, required = false, description = "national, mobile, 13, 1300, 1800, operator, international, emergency or excluded")
    private String category;

    @Parameter(name = "description", type = CommandType.STRING, required = false, description = "Note")
    private String description;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Whether the rule is used")
    private Boolean enabled;

    @Override
    public void execute() {
        VoiceCategoryRuleResponse r = service.updateCategoryRule(id, priority, direction, rateplanRegex, destinationRegex, sourceRegex, category, description, enabled);
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
