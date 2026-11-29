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
package org.apache.cloudstack.voice.ordering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;

import org.junit.Test;

public class NumberKeysTest {
    @Test
    public void portalFormsBecomeAssignmentKeys() {
        assertEquals("61862884915", NumberKeys.key("61862884915"));
        assertEquals("61862884915", NumberKeys.key("0862884915"));
        assertEquals("611300285562", NumberKeys.key("611300285562"));
        assertEquals("611300285562", NumberKeys.key("1300285562"));
        assertEquals("6186170507#", NumberKeys.key("6186170507#"));
        assertEquals("61861690###", NumberKeys.key("0861690000-0861690999"));
        assertEquals("6186169000#", NumberKeys.key("0861690000-0861690009"));
        assertEquals("618616900##", NumberKeys.key("0861690000-0861690099"));
    }

    @Test
    public void aRangeThatIsNotAWholeBlockHasNoKey() {
        assertNull(NumberKeys.key("0861690001-0861690099"));
        assertNull(NumberKeys.key("0861690000-0861690050"));
        assertNull(NumberKeys.key("0861690000-0861700099"));
        assertNull(NumberKeys.key("0412345678"));
        assertNull(NumberKeys.key("hello"));
    }

    @Test
    public void listsAndSizes() {
        assertEquals(Arrays.asList("611300285562", "618616900##"), NumberKeys.keys("611300285562, 0861690000-0861690099"));
        assertEquals(1, NumberKeys.size("61862884915"));
        assertEquals(10, NumberKeys.size("6186170507#"));
        assertEquals(100, NumberKeys.size("618616900##"));
        assertEquals(101, NumberKeys.size(Arrays.asList("618616900##", "61862884915")));
    }
}
