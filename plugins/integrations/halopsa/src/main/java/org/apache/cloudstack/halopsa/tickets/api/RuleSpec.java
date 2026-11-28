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
package org.apache.cloudstack.halopsa.tickets.api;

/** The fields of an alert rule as given to the create and update APIs; null means "not given". */
public class RuleSpec {
    public final String name;
    public final Integer priorityOrder;
    public final String source;
    public final String matchJson;
    public final String clientResolution;
    public final Integer ticketTypeId;
    public final Integer slaId;
    public final Integer priorityId;
    public final String team;
    public final Boolean customerVisible;
    public final String recoveryJson;
    public final Boolean autoResolve;
    public final Integer resolveStatusId;
    public final Integer correlateWindow;
    public final Integer reoccurNoteInterval;
    public final Boolean enabled;
    public final String note;

    public RuleSpec(String name, Integer priorityOrder, String source, String matchJson, String clientResolution, Integer ticketTypeId, Integer slaId, Integer priorityId, String team,
            Boolean customerVisible, String recoveryJson, Boolean autoResolve, Integer resolveStatusId, Integer correlateWindow, Integer reoccurNoteInterval, Boolean enabled, String note) {
        this.name = name;
        this.priorityOrder = priorityOrder;
        this.source = source;
        this.matchJson = matchJson;
        this.clientResolution = clientResolution;
        this.ticketTypeId = ticketTypeId;
        this.slaId = slaId;
        this.priorityId = priorityId;
        this.team = team;
        this.customerVisible = customerVisible;
        this.recoveryJson = recoveryJson;
        this.autoResolve = autoResolve;
        this.resolveStatusId = resolveStatusId;
        this.correlateWindow = correlateWindow;
        this.reoccurNoteInterval = reoccurNoteInterval;
        this.enabled = enabled;
        this.note = note;
    }
}
