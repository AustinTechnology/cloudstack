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
package org.apache.cloudstack.halopsa.provisioning;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.apache.cloudstack.halopsa.provisioning.model.OrderState;
import org.junit.Test;

public class OrderStateTest {

    @Test
    public void theHappyPathAndTheFailurePathAreLegal() {
        OrderState[] path = {OrderState.DETECTED, OrderState.PLANNED, OrderState.AWAITING_APPROVAL, OrderState.APPROVED, OrderState.EXECUTING, OrderState.DEPLOYED, OrderState.WRITEBACK, OrderState.COMPLETE};
        for (int i = 0; i + 1 < path.length; i++) {
            assertTrue(path[i] + " to " + path[i + 1], path[i].canMoveTo(path[i + 1]));
        }
        assertTrue(OrderState.EXECUTING.canMoveTo(OrderState.FAILED));
        assertTrue(OrderState.FAILED.canMoveTo(OrderState.EXECUTING));
        assertTrue(OrderState.FAILED.canMoveTo(OrderState.ROLLING_BACK));
        assertTrue(OrderState.ROLLING_BACK.canMoveTo(OrderState.ROLLED_BACK));
    }

    @Test
    public void nothingMovesBackwardsOrOutOfAnEndState() {
        assertFalse(OrderState.COMPLETE.canMoveTo(OrderState.EXECUTING));
        assertFalse(OrderState.ROLLED_BACK.canMoveTo(OrderState.PLANNED));
        assertFalse(OrderState.CANCELLED.canMoveTo(OrderState.PLANNED));
        assertFalse(OrderState.EXECUTING.canMoveTo(OrderState.CANCELLED));
        assertFalse(OrderState.APPROVED.canMoveTo(OrderState.AWAITING_APPROVAL));
        assertFalse(OrderState.FAILED.canMoveTo(OrderState.COMPLETE));
        assertFalse(OrderState.AWAITING_APPROVAL.canMoveTo(OrderState.EXECUTING));
    }
}
