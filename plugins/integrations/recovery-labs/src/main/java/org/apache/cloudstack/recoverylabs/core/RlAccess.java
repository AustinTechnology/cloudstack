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
package org.apache.cloudstack.recoverylabs.core;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;

import com.cloud.domain.dao.DomainDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;

/**
 * Who may see and do what (DESIGN 9). Customer visibility needs {@code recoverylabs.enabled} for the domain; every customer-scoped command checks
 * domain ownership in code, and the UI hides menus by API. Admin-only commands also carry {@code authorized = {Admin}}.
 */
public class RlAccess {
    @Inject
    private AccountManager accountManager;
    @Inject
    private DomainDao domainDao;

    private Account caller() {
        return CallContext.current().getCallingAccount();
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    public boolean isRootAdmin() {
        return accountManager.isRootAdmin(caller().getId());
    }

    public Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    public long callerDomainId() {
        return caller().getDomainId();
    }

    public void requireRootAdmin() {
        if (!isRootAdmin()) {
            throw new ServerApiException(ApiErrorCode.ACCOUNT_ERROR, "Only a Root Admin may do this");
        }
    }

    public boolean visibleDomain(long domainId) {
        if (isRootAdmin()) {
            return true;
        }
        Account a = caller();
        if (domainId == a.getDomainId()) {
            return true;
        }
        return accountManager.isDomainAdmin(a.getId()) && domainDao.isChildDomain(a.getDomainId(), domainId);
    }

    public boolean enabledFor(long domainId) {
        return isRootAdmin() || Boolean.TRUE.equals(RlConfig.Enabled.valueIn(domainId));
    }

    public boolean mayRead(long domainId) {
        return isRootAdmin() || (visibleDomain(domainId) && enabledFor(domainId));
    }

    public void requireRead(long domainId) {
        if (isRootAdmin()) {
            return;
        }
        if (!visibleDomain(domainId)) {
            throw refuse("This Recovery Labs item is not visible to your domain");
        }
        if (!enabledFor(domainId)) {
            throw refuse("Recovery Labs is not enabled for this domain");
        }
    }

    /** Start or cancel a run: a Root Admin, or a Domain Admin when {@code recoverylabs.customer.run.enabled} is true for the domain. */
    public void requireRun(long domainId) {
        requireRead(domainId);
        if (isRootAdmin()) {
            return;
        }
        if (!accountManager.isDomainAdmin(caller().getId())) {
            throw refuse("Only a Domain Admin can start or cancel a run; your role is read-only");
        }
        if (!Boolean.TRUE.equals(RlConfig.CustomerRunEnabled.valueIn(domainId))) {
            throw refuse("Starting runs is not enabled for your domain (" + RlConfig.CustomerRunEnabled.key() + " is false); ask your provider");
        }
    }
}
