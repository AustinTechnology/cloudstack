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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.acl.APIAclChecker;
import org.apache.cloudstack.acl.Role;
import org.apache.cloudstack.acl.RolePermissionEntity;
import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.acl.apikeypair.ApiKeyPair;
import org.apache.cloudstack.acl.apikeypair.ApiKeyPairPermission;

import com.cloud.user.Account;
import com.cloud.user.AccountManager;
import com.cloud.user.User;
import com.cloud.utils.component.AdapterBase;

/**
 * Hides the Recovery Labs menu from customers of a domain where {@code recoverylabs.enabled} is false (DESIGN 13.1 step 2: "menus hidden and shown by
 * API"). The UI shows a menu entry only when {@code listApis} names its list API, so this checker leaves every Recovery Labs command out of
 * {@code listApis} for them; the commands themselves keep answering as designed (empty lists, refusals). Admin-type roles are not affected.
 *
 * <p>Same pattern as File Shares' menu checker: an {@link APIAclChecker} because {@code listApis} consults only the ACL checker registry (a plain
 * {@code APIChecker} is registered but never asked), in a module whose context has {@code parent=api}. {@link #checkAccess} has no opinion, so no call
 * is refused here. A {@code listApis} signed with an API key takes the key-pair branch, which skips {@code getApisAllowedToUser}; the UI uses a
 * session, so the menu is gated.</p>
 */
public class RecoveryLabsMenuApiChecker extends AdapterBase implements APIAclChecker {
    static final String MARK = "RecoveryLab";

    @Inject
    private AccountManager accountManager;

    /** Whether the per-domain key is on; a seam for tests. */
    boolean enabled(long domainId) {
        return Boolean.TRUE.equals(RlConfig.Enabled.valueIn(domainId));
    }

    @Override
    public List<String> getApisAllowedToUser(Role role, User user, List<String> apiNames) {
        if (apiNames == null || user == null || (role != null && role.getRoleType() == RoleType.Admin) || apiNames.stream().noneMatch(n -> n.contains(MARK))) {
            return apiNames;
        }
        Account account = accountManager.getAccount(user.getAccountId());
        if (account == null || account.getId() == Account.ACCOUNT_ID_SYSTEM || enabled(account.getDomainId())) {
            return apiNames;
        }
        List<String> out = new ArrayList<>(apiNames);
        out.removeIf(n -> n.contains(MARK));
        return out;
    }

    @Override
    public boolean checkAccess(User user, String apiCommandName, ApiKeyPair keyPair, ApiKeyPairPermission... apiKeyPairPermissions) {
        return false;
    }

    @Override
    public boolean checkAccess(Account account, String apiCommandName, ApiKeyPair keyPair, ApiKeyPairPermission... apiKeyPairPermissions) {
        return false;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public List<RolePermissionEntity> getImplicitRolePermissions(RoleType roleType) {
        return Collections.emptyList();
    }
}
