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
package org.apache.cloudstack.unifios.core;

/**
 * The role and ownership rules (DESIGN 2.1, decision D4), kept free of CloudStack types so they can be tested. A User sees and creates only for their
 * own account and cannot restart or delete; a Domain Admin does all of that for any account in their domain subtree; the root admin does everything.
 */
public final class AccessPolicy {
    public enum Role {
        ROOT_ADMIN, DOMAIN_ADMIN, USER
    }

    /** Domain tree lookup. */
    public interface Domains {
        /** True when {@code child} is {@code parent} or below it. */
        boolean isSameOrChild(long parent, long child);
    }

    private final Role role;
    private final long accountId;
    private final long domainId;
    private final Domains domains;

    public AccessPolicy(Role role, long accountId, long domainId, Domains domains) {
        this.role = role;
        this.accountId = accountId;
        this.domainId = domainId;
        this.domains = domains;
    }

    public boolean isRoot() {
        return role == Role.ROOT_ADMIN;
    }

    public boolean isAdmin() {
        return role != Role.USER;
    }

    /** May the caller see an object owned by this account and domain? */
    public boolean canSee(long ownerDomainId, long ownerAccountId) {
        switch (role) {
            case ROOT_ADMIN:
                return true;
            case DOMAIN_ADMIN:
                return domains.isSameOrChild(domainId, ownerDomainId);
            default:
                return ownerAccountId == accountId;
        }
    }

    /** Restart and delete: Domain Admin and root admin only, on objects they can see. */
    public boolean canOperate(long ownerDomainId, long ownerAccountId) {
        return isAdmin() && canSee(ownerDomainId, ownerAccountId);
    }

    /** May the caller create a controller owned by this account? A User only for themselves. */
    public boolean canCreateFor(long ownerDomainId, long ownerAccountId) {
        return canSee(ownerDomainId, ownerAccountId);
    }
}
