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
package org.apache.cloudstack.siteconnection.driver;

import java.util.Date;
import java.util.List;

import org.apache.cloudstack.siteconnection.SiteConnectionProviderVO;
import org.apache.cloudstack.siteconnection.SiteConnectionVO;

import com.cloud.utils.component.Adapter;

/**
 * One carrier API (Aussie Broadband Carbon first; Vocus and Virtutel later).
 * Operations a carrier does not offer throw {@link UnsupportedOperationException}
 * with a message the UI can show.
 */
public interface SiteConnectionDriver extends Adapter {
    /** Value stored in site_connection_provider.provider_type, e.g. "carbon". */
    String getProviderType();

    /** Default API base URL for this carrier. */
    String getDefaultUrl();

    /** Log in and make one cheap read, so a bad credential fails at registration. */
    void validate(SiteConnectionProviderVO provider);

    /** Every active service on the account. */
    List<RemoteService> listServices(SiteConnectionProviderVO provider);

    /** Diagnostics and resets the carrier currently offers for this service. */
    List<Action> listActions(SiteConnectionProviderVO provider, SiteConnectionVO connection);

    /** Start an action; returns its first state (finished or running with a reference to poll). */
    ActionResult startAction(SiteConnectionProviderVO provider, SiteConnectionVO connection, Action action);

    /** Poll a running action. */
    ActionResult pollAction(SiteConnectionProviderVO provider, SiteConnectionVO connection, String externalRef);

    PlanOptions listPlans(SiteConnectionProviderVO provider, SiteConnectionVO connection);

    /** Request a speed-tier change; returns the carrier's acknowledgement text. */
    String changePlan(SiteConnectionProviderVO provider, SiteConnectionVO connection, String planRef, boolean now);

    /** Whether {@link #checkSession} means anything for this service. */
    boolean supportsSessionCheck(SiteConnectionVO connection);

    /** Whether the carrier sees the service's session up; null when it cannot tell. Must be cheap: it is polled. */
    Boolean checkSession(SiteConnectionProviderVO provider, SiteConnectionVO connection);

    /** Current and upcoming outages or maintenance the carrier has recorded for the service (resolved ones excluded). */
    List<Outage> listOutages(SiteConnectionProviderVO provider, SiteConnectionVO connection);

    /** Daily usage for the month containing the given day. */
    List<UsageDay> listUsage(SiteConnectionProviderVO provider, SiteConnectionVO connection, Date dayInMonth);

    /** Numeric metrics to record from a finished action's output (for example DSL sync rates from a line state test). */
    java.util.Map<String, Double> metrics(String actionId, String outputJson);

    /** Cancel the service on the given date. */
    String cancel(SiteConnectionProviderVO provider, SiteConnectionVO connection, Date closeDate, String reason);
}
