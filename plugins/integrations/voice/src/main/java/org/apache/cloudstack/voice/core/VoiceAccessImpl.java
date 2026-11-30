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
package org.apache.cloudstack.voice.core;

import javax.inject.Inject;

import org.apache.cloudstack.api.ApiErrorCode;
import org.apache.cloudstack.api.ServerApiException;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.framework.config.ConfigKey;
import org.apache.cloudstack.voice.spi.VoiceAccess;

import com.cloud.domain.dao.DomainDao;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;

public class VoiceAccessImpl implements VoiceAccess {
    @Inject
    private AccountManager accountManager;
    @Inject
    private DomainDao domainDao;

    protected Account caller() {
        return CallContext.current().getCallingAccount();
    }

    protected boolean switchOn(ConfigKey<Boolean> key, long domainId) {
        return Boolean.TRUE.equals(key.valueIn(domainId));
    }

    protected boolean voiceEnabled(long domainId) {
        return Boolean.TRUE.equals(VoiceConfig.Enabled.valueIn(domainId));
    }

    private static ServerApiException refuse(String message) {
        return new ServerApiException(ApiErrorCode.UNSUPPORTED_ACTION_ERROR, message);
    }

    @Override
    public boolean isRootAdmin() {
        return accountManager.isRootAdmin(caller().getId());
    }

    @Override
    public long callerDomainId() {
        return caller().getDomainId();
    }

    @Override
    public Long callerUserId() {
        return CallContext.current().getCallingUserId();
    }

    @Override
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

    @Override
    public boolean enabledFor(long domainId) {
        return isRootAdmin() || voiceEnabled(domainId);
    }

    @Override
    public boolean mayRead(Long domainId) {
        if (isRootAdmin()) {
            return true;
        }
        return domainId != null && visibleDomain(domainId) && enabledFor(domainId);
    }

    @Override
    public void requireRead(Long domainId) {
        if (isRootAdmin()) {
            return;
        }
        if (domainId == null || !visibleDomain(domainId)) {
            throw refuse("This Voice item is not visible to your domain");
        }
        if (!enabledFor(domainId)) {
            throw refuse("Voice is not enabled for this domain");
        }
    }

    @Override
    public void requireEdit(long domainId) {
        requireRead(domainId);
        if (isRootAdmin()) {
            return;
        }
        if (!accountManager.isDomainAdmin(caller().getId())) {
            throw refuse("Only a Domain Admin can change Voice settings; your role is read-only");
        }
    }

    @Override
    public void requireSwitch(long domainId, ConfigKey<Boolean> key) {
        requireEdit(domainId);
        if (isRootAdmin()) {
            return;
        }
        if (!switchOn(key, domainId)) {
            throw refuse("This change is not enabled for your domain (" + key.key() + " is false); ask your provider");
        }
    }
}
