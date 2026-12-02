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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.apache.cloudstack.unifios.core.AccessPolicy.Domains;
import org.apache.cloudstack.unifios.core.AccessPolicy.Role;
import org.junit.Test;

/**
 * DESIGN 2.1 and D4. Domain tree used here: 1 (root) has children 10 and 20; 10 has child 11. Account 100 and 101 are in domain 10, 110 is in
 * domain 11, 200 is in domain 20.
 */
public class AccessPolicyTest {
    private static final Domains TREE = (parent, child) -> {
        if (parent == child || parent == 1) {
            return true;
        }
        return parent == 10 && child == 11;
    };

    private static AccessPolicy user() {
        return new AccessPolicy(Role.USER, 100, 10, TREE);
    }

    private static AccessPolicy domainAdmin() {
        return new AccessPolicy(Role.DOMAIN_ADMIN, 101, 10, TREE);
    }

    private static AccessPolicy root() {
        return new AccessPolicy(Role.ROOT_ADMIN, 2, 1, TREE);
    }

    @Test
    public void aUserSeesOnlyTheirOwnAccount() {
        assertTrue(user().canSee(10, 100));
        assertFalse("same domain, other account", user().canSee(10, 101));
        assertFalse(user().canSee(20, 200));
    }

    @Test
    public void aUserCannotRestartOrDeleteEvenTheirOwn() {
        assertFalse(user().canOperate(10, 100));
    }

    @Test
    public void aUserMayCreateOnlyForThemselves() {
        assertTrue(user().canCreateFor(10, 100));
        assertFalse(user().canCreateFor(10, 101));
        assertFalse(user().canCreateFor(11, 110));
    }

    @Test
    public void aDomainAdminSeesAndOperatesOnTheSubtree() {
        AccessPolicy da = domainAdmin();
        assertTrue(da.canSee(10, 100));
        assertTrue(da.canSee(11, 110));
        assertTrue(da.canOperate(11, 110));
        assertTrue(da.canCreateFor(11, 110));
        assertFalse("another domain: the caller is told it does not exist", da.canSee(20, 200));
        assertFalse(da.canOperate(20, 200));
        assertFalse(da.canCreateFor(20, 200));
        assertFalse("the parent is outside the subtree", da.canSee(1, 2));
    }

    @Test
    public void rootSeesAndOperatesOnEverything() {
        assertTrue(root().canSee(20, 200));
        assertTrue(root().canOperate(20, 200));
        assertTrue(root().canCreateFor(20, 200));
        assertTrue(root().isRoot());
        assertTrue(root().isAdmin());
        assertFalse(user().isAdmin());
        assertFalse(domainAdmin().isRoot());
    }
}
