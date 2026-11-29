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
package org.apache.cloudstack.halopsa.tickets;

import java.util.List;

import org.apache.cloudstack.halopsa.tickets.api.RuleSpec;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloAlertRuleResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloMaintenanceWindowResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloSignalResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketLinkResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketResponse;
import org.apache.cloudstack.halopsa.tickets.api.response.HaloTicketTypeResponse;

import com.cloud.utils.component.PluggableService;

/** Tickets and alerting: the alert rules, maintenance windows and link/signal views (admin) and the customer portal (own client's tickets). */
public interface HaloTicketService extends PluggableService {
    String EVENT_RULE_CREATE = "HALO.ALERTRULE.CREATE";
    String EVENT_RULE_UPDATE = "HALO.ALERTRULE.UPDATE";
    String EVENT_RULE_DELETE = "HALO.ALERTRULE.DELETE";
    String EVENT_MAINTENANCE_CREATE = "HALO.MAINTENANCE.CREATE";
    String EVENT_MAINTENANCE_DELETE = "HALO.MAINTENANCE.DELETE";
    String EVENT_TICKET_CREATE = "HALO.TICKET.CREATE";
    String EVENT_TICKET_REPLY = "HALO.TICKET.REPLY";

    List<HaloAlertRuleResponse> listRules(String id);

    HaloAlertRuleResponse createRule(RuleSpec spec);

    HaloAlertRuleResponse updateRule(String id, RuleSpec spec);

    void deleteRule(String id);

    List<HaloMaintenanceWindowResponse> listWindows(String id, Boolean activeOnly);

    HaloMaintenanceWindowResponse createWindow(String scope, String scopeId, String starts, String ends, String reason);

    void deleteWindow(String id);

    List<HaloTicketLinkResponse> listLinks(String state, Long haloClientId, String resourceId, String origin);

    List<HaloSignalResponse> listSignals(String outcome, String dedupeKey);

    List<HaloTicketResponse> listTickets(Long id, Long haloClientId, String state, String resourceId, String keyword);

    List<HaloTicketTypeResponse> listTicketTypes();

    HaloTicketResponse createTicket(String summary, String details, long ticketTypeId, String resourceId, Long haloClientId);

    HaloTicketResponse addReply(long ticketId, String note, Boolean internal);
}
