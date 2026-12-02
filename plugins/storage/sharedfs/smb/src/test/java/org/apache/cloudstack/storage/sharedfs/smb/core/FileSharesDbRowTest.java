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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class FileSharesDbRowTest {
    @Test
    public void aTinyintOneColumnReadAsBooleanWorksForEveryAccessor() {
        // found in the P3 lab: Connector/J hands fileshare_share.abe (TINYINT(1)) back as a Boolean
        Map<String, Object> m = new HashMap<>();
        m.put("abe", Boolean.TRUE);
        m.put("off", Boolean.FALSE);
        m.put("n", 7L);
        m.put("i", 3);
        FileSharesDb.Row r = new FileSharesDb.Row(m);
        assertTrue(r.bool("abe"));
        assertFalse(r.bool("off"));
        assertFalse(r.bool("missing"));
        assertEquals(Long.valueOf(1), r.lng("abe"));
        assertEquals(0, r.integer("off", 9));
        assertEquals(Long.valueOf(7), r.lng("n"));
        assertEquals(3, r.integer("i", 9));
        assertTrue(r.bool("i"));
    }
}
