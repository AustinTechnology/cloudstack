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
package org.apache.cloudstack.hyperv.migration;

import static org.junit.Assert.assertEquals;

import java.lang.reflect.Field;
import org.apache.cloudstack.alert.AlertService;
import org.junit.Test;

/** Alert numbers are shared by every fork plugin; see Docs/Core/ALERT-TYPES.md (120 site connections, 121 HaloPSA, 122 Voice, 123 this plugin). */
public class AlertTypeTest {
    @Test
    public void usesAllocatedAlertType() throws Exception {
        Field f = JobCatalog.class.getDeclaredField("ALERT");
        f.setAccessible(true);
        AlertService.AlertType type = (AlertService.AlertType) f.get(null);
        assertEquals(123, type.getType());
        assertEquals("ALERT.HYPERV.MIGRATION", type.getName());
    }
}
