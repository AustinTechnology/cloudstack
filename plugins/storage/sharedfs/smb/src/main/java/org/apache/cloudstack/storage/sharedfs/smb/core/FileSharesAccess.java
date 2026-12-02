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
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSLifeCycle.Operation;

import com.cloud.domain.DomainVO;
import com.cloud.domain.dao.DomainDao;
import com.cloud.exception.PermissionDeniedException;
import com.cloud.user.Account;
import com.cloud.user.AccountManager;

/**
 * The role table of DESIGN 9.1 and the per-domain enable key of 9.2, in one place. The stock SharedFS commands are authorised for every
 * role at 4.23, so these rules are applied by the provider hook {@code authorizeOperation} (and by the plugin's own commands), not by role
 * permissions alone.
 *
 * <ul>
 * <li>Root admin and the system account (the garbage collector): everything, whatever the enable key says.</li>
 * <li>Domain Admin and Resource Admin of an enabled domain: everything except expunge and recover.</li>
 * <li>Everyone else: list only.</li>
 * </ul>
 */
public class FileSharesAccess {
    public static final String DISABLED = "File Shares is not enabled for this domain";

    @Inject
    private AccountManager accountMgr;
    @Inject
    private DomainDao domainDao;

    public boolean isRootOrSystem(Account caller) {
        return caller == null || caller.getId() == Account.ACCOUNT_ID_SYSTEM || accountMgr.isRootAdmin(caller.getId());
    }

    public boolean isDomainAdmin(Account caller) {
        return accountMgr.isDomainAdmin(caller.getId()) || accountMgr.isResourceDomainAdmin(caller.getId());
    }

    /** Whether the per-domain key is on; a seam for tests. */
    boolean enabled(long domainId) {
        return Boolean.TRUE.equals(FileSharesConfig.Enabled.valueIn(domainId));
    }

    /** Refuses a customer call when the domain is not enabled. Root admins pass. */
    public void requireEnabled(Account caller, long domainId) {
        if (!isRootOrSystem(caller) && !enabled(domainId)) {
            throw new PermissionDeniedException(DISABLED);
        }
    }

    /** A plugin command that changes things: enabled domain and at least Domain Admin. */
    public void requireManage(Account caller, long domainId) {
        if (isRootOrSystem(caller)) {
            return;
        }
        requireEnabled(caller, domainId);
        if (!isDomainAdmin(caller)) {
            throw new PermissionDeniedException("Only a Domain Admin can change a file server; your role is read-only");
        }
    }

    /** The hook of the SMBGATEWAY provider: applies the DESIGN 9.1 table to a stock operation on a file server. */
    public void authorize(SharedFS fs, Operation op, Account caller) {
        if (isRootOrSystem(caller)) {
            return;
        }
        requireEnabled(caller, fs.getDomainId());
        if (op == Operation.RECOVER || op == Operation.EXPUNGE) {
            throw new PermissionDeniedException("Only a root admin can " + (op == Operation.RECOVER ? "recover" : "expunge") + " a file server");
        }
        if (!isDomainAdmin(caller)) {
            throw new PermissionDeniedException("Only a Domain Admin can change a file server; your role is read-only");
        }
    }

    /**
     * Visibility for the list commands: null means every domain (root admin); otherwise the caller's domain and, for a Domain Admin, its
     * child domains. A normal user additionally sees only its own account, see {@link #restrictToAccount}.
     */
    public List<Long> visibleDomainIds(Account caller) {
        if (isRootOrSystem(caller)) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        ids.add(caller.getDomainId());
        if (isDomainAdmin(caller)) {
            DomainVO d = domainDao.findById(caller.getDomainId());
            if (d != null) {
                for (DomainVO child : domainDao.findAllChildren(d.getPath(), d.getId())) {
                    ids.add(child.getId());
                }
            }
        }
        return ids;
    }

    /** The account a list must be restricted to: the caller's own for a normal user, none for admins. */
    public Long restrictToAccount(Account caller) {
        return isRootOrSystem(caller) || isDomainAdmin(caller) ? null : caller.getId();
    }
}
