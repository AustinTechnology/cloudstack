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
package org.apache.cloudstack.storage.sharedfs.smb.shares;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class AclAndStatusTest {
    @Test
    public void defaultsGiveDomainAdminsFullControl() {
        Acl a = Acl.defaults();
        assertEquals(List.of("Domain Admins"), a.fullControl);
        assertTrue(a.change.isEmpty() && a.read.isEmpty());
    }

    @Test
    public void aclRoundTripsThroughItsStoredJson() {
        Acl a = new Acl(List.of("A", "CORP\\B"), List.of("C"), List.of());
        String json = a.toJson();
        assertEquals("{\"fullcontrol\":[\"A\",\"CORP\\\\B\"],\"change\":[\"C\"],\"read\":[]}", json);
        Acl b = Acl.fromJson(json);
        assertEquals(a.fullControl, b.fullControl);
        assertEquals(a.change, b.change);
        assertEquals(a.read, b.read);
    }

    @Test
    public void unreadableStoredAclFallsBackToTheDefaults() {
        assertEquals(Acl.defaults().fullControl, Acl.fromJson(null).fullControl);
        assertEquals(Acl.defaults().fullControl, Acl.fromJson("not json").fullControl);
    }

    @Test
    public void statusEntriesAreFoundByNameWithoutCase() {
        ShareStatus st = ShareStatus.parse("{\"health\":\"ok\",\"shares\":[{\"name\":\"Finance\",\"state\":\"ok\",\"usedBytes\":1234,\"quotaBytes\":5000},"
                + "{\"name\":\"Bad\",\"state\":\"error\",\"error\":\"no such group\"},{\"name\":\"Implied\"}]}");
        ShareStatus.Entry f = st.get("finance");
        assertTrue(f.ok);
        assertEquals(Long.valueOf(1234), f.usedBytes);
        assertEquals(Long.valueOf(5000), f.quotaBytes);
        ShareStatus.Entry b = st.get("BAD");
        assertFalse(b.ok);
        assertEquals("no such group", b.error);
        assertNull(b.usedBytes);
        assertTrue(st.get("implied").ok);
        assertNull(st.get("missing"));
    }

    @Test
    public void anUnusableStatusHasNoShares() {
        assertNull(ShareStatus.parse(null).get("x"));
        assertNull(ShareStatus.parse("").get("x"));
        assertNull(ShareStatus.parse("{broken").get("x"));
        assertNull(ShareStatus.parse("{\"shares\":\"nope\"}").get("x"));
    }
}
