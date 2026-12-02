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
package org.apache.cloudstack.storage.sharedfs.smb.core;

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
import com.cloud.user.AccountVO;
import com.cloud.user.User;
import com.cloud.user.dao.AccountDao;
import com.cloud.utils.component.AdapterBase;

/**
 * Hides the File Servers menu from customers of a domain where {@code fileshares.enabled} is false: the UI shows the menu entry only when
 * {@code listApis} names {@code listFileServers}, so this checker leaves that one name out of {@code listApis} for them. It never refuses a
 * call ({@link #checkAccess} has no opinion), so the list command itself keeps answering as designed. Root admins are not affected
 * ({@code listApis} skips the checkers for the root admin role; any other Admin-type role is passed through here too).
 *
 * <p>It is an {@link APIAclChecker} because {@code listApis} (ApiDiscoveryServiceImpl) only consults the ACL checker registry; a plain
 * {@code APIChecker} is registered but never asked (seen in the lab). Its default {@code getApisAllowedToAccount} keeps every API (checkAccess
 * never throws), so the role-escalation check in AccountManagerImpl is unaffected. A {@code listApis} call signed with an API key takes the
 * key-pair branch, which skips {@code getApisAllowedToUser}; the UI uses a session, so the menu is gated.</p>
 *
 * <p>Lives in its own module context with {@code parent=api}, because API checkers are only collected from the api context's children.</p>
 */
public class FileSharesMenuApiChecker extends AdapterBase implements APIAclChecker {
    public static final String MENU_API = "listFileServers";

    @Inject
    private AccountDao accountDao;

    /** Whether the per-domain key is on; a seam for tests. */
    boolean enabled(long domainId) {
        return Boolean.TRUE.equals(FileSharesConfig.Enabled.valueIn(domainId));
    }

    @Override
    public List<String> getApisAllowedToUser(Role role, User user, List<String> apiNames) {
        if (apiNames == null || !apiNames.contains(MENU_API) || user == null || (role != null && role.getRoleType() == RoleType.Admin)) {
            return apiNames;
        }
        AccountVO account = accountDao.findById(user.getAccountId());
        if (account == null || account.getId() == Account.ACCOUNT_ID_SYSTEM || enabled(account.getDomainId())) {
            return apiNames;
        }
        List<String> out = new ArrayList<>(apiNames);
        out.remove(MENU_API);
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
