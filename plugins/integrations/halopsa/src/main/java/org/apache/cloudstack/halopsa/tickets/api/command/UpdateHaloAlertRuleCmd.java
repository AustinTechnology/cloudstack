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
package org.apache.cloudstack.halopsa.tickets.api.command;

import javax.inject.Inject;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.halopsa.tickets.HaloTicketService;
import org.apache.cloudstack.halopsa.tickets.api.RuleSpec;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloAlertRuleResponse;

@APICommand(name = "updateHaloAlertRule", description = "Updates an alert-to-ticket rule; only the given fields change.", responseObject = HaloAlertRuleResponse.class,
        requestHasSensitiveInfo = false, responseHasSensitiveInfo = false, since = "4.23.0",
        authorized = {RoleType.Admin})
public class UpdateHaloAlertRuleCmd extends BaseCmd {

    @Inject
    private HaloTicketService service;

    @Parameter(name = "id", type = CommandType.STRING, required = true, description = "Rule id")
    private String id;

    @Parameter(name = "name", type = CommandType.STRING, required = false, description = "Rule name")
    private String name;

    @Parameter(name = "priorityorder", type = CommandType.INTEGER, required = false, description = "Evaluation order, lowest first (default 100)")
    private Integer priorityOrder;

    @Parameter(name = "source", type = CommandType.STRING, required = false, description = "alert (default), event, vm_state or plugin")
    private String source;

    @Parameter(name = "matchjson", type = CommandType.STRING, required = false, description = "Match document: names, name_prefixes, subject_regex, exclude_regex, key_regex, key_strip, entity_type, entity_regex, event_types, levels", length = 4000)
    private String matchJson;

    @Parameter(name = "clientresolution", type = CommandType.STRING, required = false, description = "resource, domain or internal (default)")
    private String clientResolution;

    @Parameter(name = "tickettypeid", type = CommandType.INTEGER, required = false, description = "Halo ticket type id (default 27)")
    private Integer ticketTypeId;

    @Parameter(name = "slaid", type = CommandType.INTEGER, required = false, description = "Halo SLA id")
    private Integer slaId;

    @Parameter(name = "priorityid", type = CommandType.INTEGER, required = false, description = "Halo priority id (local to the SLA)")
    private Integer priorityId;

    @Parameter(name = "team", type = CommandType.STRING, required = false, description = "Halo team name")
    private String team;

    @Parameter(name = "customervisible", type = CommandType.BOOLEAN, required = false, description = "Show the ticket to the customer in the portal (default false)")
    private Boolean customerVisible;

    @Parameter(name = "recoveryjson", type = CommandType.STRING, required = false, description = "Recovery document: subject_regex and/or probe (host_up, vm_running)", length = 2000)
    private String recoveryJson;

    @Parameter(name = "autoresolve", type = CommandType.BOOLEAN, required = false, description = "Resolve on recovery when nobody worked the ticket (default true)")
    private Boolean autoResolve;

    @Parameter(name = "resolvestatusid", type = CommandType.INTEGER, required = false, description = "Halo status id used to resolve (default 9; 20 closes silently)")
    private Integer resolveStatusId;

    @Parameter(name = "correlatewindow", type = CommandType.INTEGER, required = false, description = "Seconds an open ticket absorbs repeats (default 86400)")
    private Integer correlateWindow;

    @Parameter(name = "reoccurnoteinterval", type = CommandType.INTEGER, required = false, description = "Minimum seconds between re-occurrence notes (default 3600)")
    private Integer reoccurNoteInterval;

    @Parameter(name = "enabled", type = CommandType.BOOLEAN, required = false, description = "Whether the rule is evaluated (default true)")
    private Boolean enabled;

    @Parameter(name = "note", type = CommandType.STRING, required = false, description = "Admin note", length = 500)
    private String note;

    @Override
    public void execute() {
        HaloAlertRuleResponse r = service.updateRule(id, new RuleSpec(name, priorityOrder, source, matchJson, clientResolution, ticketTypeId, slaId, priorityId, team, customerVisible, recoveryJson, autoResolve, resolveStatusId, correlateWindow, reoccurNoteInterval, enabled, note));
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
