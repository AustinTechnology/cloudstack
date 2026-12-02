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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.cloudstack.framework.config.ConfigKey;
import org.junit.Test;

public class FileSharesConfigTest {
    @Test
    public void theDomainKeyIsOffByDefaultAndScopedToTheDomain() {
        assertEquals("fileshares.enabled", FileSharesConfig.Enabled.key());
        assertEquals("false", FileSharesConfig.Enabled.defaultValue());
        assertEquals(ConfigKey.Scope.Domain, FileSharesConfig.Enabled.getScopes().get(0));
    }

    @Test
    public void allowListsAndTemplatesAreEmptyByDefault() {
        assertEquals("", FileSharesConfig.SambaTemplate.defaultValue());
        assertEquals("", FileSharesConfig.WindowsTemplate.defaultValue());
        assertEquals("", FileSharesConfig.ServiceOfferings.defaultValue());
        assertEquals("", FileSharesConfig.DiskOfferings.defaultValue());
        assertEquals("600", FileSharesConfig.JobTimeout.defaultValue());
    }

    @Test
    public void everyKeyIsUniqueAndNamedFileshares() {
        Set<String> names = new HashSet<>();
        for (ConfigKey<?> k : FileSharesConfig.keys()) {
            assertTrue(k.key(), k.key().startsWith("fileshares."));
            assertTrue("duplicate " + k.key(), names.add(k.key()));
        }
        assertEquals(8, names.size());
    }

    @Test
    public void restoresHaveTheirOwnLongerTimeout() {
        assertEquals("fileshares.restore.timeout", FileSharesConfig.RestoreTimeout.key());
        assertEquals(14400, FileSharesConfig.timeoutFor(FileSharesConfig.RESTORE_JOB_KIND));
        assertEquals(600, FileSharesConfig.timeoutFor("apply"));
        assertEquals(600, FileSharesConfig.timeoutFor("snapshot-create"));
    }

    @Test
    public void templateKeyPerFlavour() {
        assertSame(FileSharesConfig.SambaTemplate, FileSharesConfig.templateKey("samba"));
        assertSame(FileSharesConfig.WindowsTemplate, FileSharesConfig.templateKey("windows"));
        assertNull(FileSharesConfig.templateKey("nfs"));
    }

    @Test
    public void parseListDropsBlanksAndTrims() {
        assertEquals(List.of("a", "b", "c"), FileSharesConfig.parseList(" a, b ,,c ,"));
        assertTrue(FileSharesConfig.parseList(null).isEmpty());
        assertTrue(FileSharesConfig.parseList("  ").isEmpty());
    }

    @Test
    public void anEmptyAllowListAllowsNothingAndEntriesMatchByIdOrUuid() {
        assertFalse(FileSharesConfig.allowed("", 7, "u-7"));
        assertFalse(FileSharesConfig.allowed(null, 7, "u-7"));
        assertTrue(FileSharesConfig.allowed("3, 7", 7, "u-7"));
        assertTrue(FileSharesConfig.allowed("U-7", 9, "u-7"));
        assertFalse(FileSharesConfig.allowed("70,17", 7, "u-8"));
    }
}
