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
package org.apache.cloudstack.licensing.core;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;

import com.cloud.domain.dao.DomainDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;

/**
 * Who may read what (DESIGN 11, 12). A root admin reads everything. A Domain Admin or User reads only their own domain tree, and only when
 * {@code licensing.customer.view.enabled} is true for that domain. Every write command is root-admin only ({@code authorized}); a customer that
 * somehow reaches a write is refused here as well. {@code authorized=} alone is not relied on.
 */
public class LicensingAccess {
    @Inject
    private AccountManager accountManager;
    @Inject
    private DomainDao domainDao;

    protected Account caller() {
        return CallContext.current().getCallingAccount();
    }

    public boolean isRootAdmin() {
        return accountManager.isRootAdmin(caller().getId());
    }

    public long callerDomainId() {
        return caller().getDomainId();
    }

    public Long callerUserId() {
        return CallContext.current().getCallingUserId();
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

    public boolean customerViewOn(long domainId) {
        return Boolean.TRUE.equals(LicensingConfig.CustomerViewEnabled.valueIn(domainId));
    }

    public boolean mayRead(long domainId) {
        return isRootAdmin() || (visibleDomain(domainId) && customerViewOn(domainId));
    }

    public void requireRead(long domainId) {
        if (isRootAdmin()) {
            return;
        }
        if (!visibleDomain(domainId)) {
            throw refuse("This Licensing item is not visible to your domain");
        }
        if (!customerViewOn(domainId)) {
            throw refuse("Licence usage is not enabled for this domain");
        }
    }

    public void requireAdmin() {
        if (!isRootAdmin()) {
            throw refuse("Only a root administrator can change Licensing data");
        }
    }

    static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }
}
