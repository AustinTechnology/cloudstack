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
package org.apache.cloudstack.unifios.setup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.apache.cloudstack.unifios.kube.KubeException;
import org.junit.Test;

/** A failed setup is explained in plain words, and nothing technical reaches the customer. */
public class SetupFailureTest {
    @Test
    public void ourOwnSentencesPassThrough() {
        assertEquals("The restore did not finish in time", SetupFailure.reason(new IllegalStateException("The restore did not finish in time")));
    }

    @Test
    public void technicalMessagesAreReplaced() {
        assertEquals("An unexpected error stopped the setup", SetupFailure.reason(new IllegalStateException("java.io.IOException: boom")));
        assertEquals("An unexpected error stopped the setup", SetupFailure.reason(new IllegalStateException()));
        assertEquals("An unexpected error stopped the setup", SetupFailure.reason(new NullPointerException("x")));
        assertEquals("The platform could not reach the console", SetupFailure.reason(new KubeException(0, "https://10.0.0.1:6443 refused")));
        assertFalse(SetupFailure.reason(new KubeException(500, "https://10.0.0.1:6443 broke")).contains("://"));
    }

    @Test
    public void guidanceNamesTheReasonAndTheWayOut() {
        String g = SetupFailure.guidance("The restore did not finish in time.");
        assertTrue(g.startsWith("Setup didn't complete: The restore did not finish in time. Delete this controller and create it again"));
        assertTrue(SetupFailure.guidance(null).contains("the reason was not recorded"));
    }

    @Test
    public void theReasonComesBackFromTheHistoryText() {
        assertEquals("X y", SetupFailure.fromEvent(SetupFailure.EVENT_PREFIX + "X y"));
    }
}
