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
package org.apache.cloudstack.siteconnection;

import java.util.Date;
import java.util.List;

import org.apache.cloudstack.siteconnection.api.response.SiteConnectionActionResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionJobResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionPlansResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionProviderResponse;
import org.apache.cloudstack.siteconnection.api.response.SiteConnectionResponse;

import com.cloud.utils.Pair;
import com.cloud.utils.component.PluggableService;

public interface SiteConnectionService extends PluggableService {
    String EVENT_PROVIDER_ADD = "SITECONNECTION.PROVIDER.ADD";
    String EVENT_PROVIDER_UPDATE = "SITECONNECTION.PROVIDER.UPDATE";
    String EVENT_PROVIDER_DELETE = "SITECONNECTION.PROVIDER.DELETE";
    String EVENT_SYNC = "SITECONNECTION.SYNC";
    String EVENT_ASSIGN = "SITECONNECTION.ASSIGN";
    String EVENT_TEST = "SITECONNECTION.TEST";
    String EVENT_RESET = "SITECONNECTION.RESET";
    String EVENT_PLAN_CHANGE = "SITECONNECTION.PLAN.CHANGE";
    String EVENT_CANCEL = "SITECONNECTION.CANCEL";
    String EVENT_UPDATE = "SITECONNECTION.UPDATE";
    String EVENT_SCHEDULE = "SITECONNECTION.SCHEDULE";

    SiteConnectionProviderVO addProvider(String name, String type, String url, String username, String password, Boolean enabled);

    SiteConnectionProviderVO updateProvider(String id, String name, String url, String username, String password, Boolean enabled);

    void deleteProvider(String id);

    List<SiteConnectionProviderVO> listProviders(String id);

    /** Sync one provider, or every enabled provider when id is null. Returns a summary. */
    String sync(String providerId);

    Pair<List<SiteConnectionVO>, Integer> listConnections(String id, String domainId, Boolean unassigned, String type, String providerId,
                                                         String keyword, Long startIndex, Long pageSize);

    SiteConnectionVO assign(String id, String domainId);

    List<SiteConnectionActionResponse> listActions(String id);

    SiteConnectionJobVO runAction(String id, String action, boolean disruptive);

    List<SiteConnectionJobVO> listJobs(String connectionId, String jobId);

    SiteConnectionPlansResponse listPlans(String id);

    String changePlan(String id, String planRef, boolean now);

    String cancel(String id, Date closeDate, String reason);

    SiteConnectionResponse createResponse(SiteConnectionVO connection);

    SiteConnectionProviderResponse createProviderResponse(SiteConnectionProviderVO provider);

    SiteConnectionJobResponse createJobResponse(SiteConnectionJobVO job);

    SiteConnectionVO findAccessible(String id);

    SiteConnectionVO findById(long id);

    List<org.apache.cloudstack.siteconnection.api.response.SiteConnectionEventResponse> listEvents(String connectionId);

    SiteConnectionVO updateConnection(String id, Boolean preferPing, String pingTarget);

    List<SiteConnectionStore.Sample> listMetrics(String id, List<String> metrics, Date from, Date to);

    List<SiteConnectionStore.Usage> listUsage(String id, Date from, Date to);

    SiteConnectionStore.Schedule createSchedule(String id, String action, int intervalHours, Date firstRun);

    List<SiteConnectionStore.Schedule> listSchedules(String connectionId);

    SiteConnectionStore.Schedule updateSchedule(String id, Integer intervalHours, Boolean enabled);

    void deleteSchedule(String id);

    List<SiteConnectionStore.Maintenance> listMaintenance(String connectionId, boolean includePast);

    org.apache.cloudstack.siteconnection.api.response.SiteConnectionScheduleResponse createScheduleResponse(SiteConnectionStore.Schedule s);

    org.apache.cloudstack.siteconnection.api.response.SiteConnectionMaintenanceResponse createMaintenanceResponse(SiteConnectionStore.Maintenance m);
}
