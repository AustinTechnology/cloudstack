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
package org.apache.cloudstack.halopsa.provisioning.model;

import java.util.EnumSet;
import java.util.Set;

/** Order states (DESIGN 9.3) and the legal moves between them. */
public enum OrderState {
    DETECTED, WAITING_HALO_APPROVAL, NEEDS_INPUT, PLANNED, AWAITING_APPROVAL, APPROVED, EXECUTING, DEPLOYED, WRITEBACK, COMPLETE, FAILED, ROLLING_BACK, ROLLED_BACK, CANCELLED;

    public static final Set<OrderState> PRE_APPROVAL = EnumSet.of(DETECTED, WAITING_HALO_APPROVAL, NEEDS_INPUT, PLANNED, AWAITING_APPROVAL);
    public static final Set<OrderState> ACTIVE = EnumSet.of(APPROVED, EXECUTING, DEPLOYED, WRITEBACK, ROLLING_BACK);
    public static final Set<OrderState> TERMINAL = EnumSet.of(COMPLETE, ROLLED_BACK, CANCELLED);
    /** States an administrator has to look at. */
    public static final Set<OrderState> NEEDS_ATTENTION = EnumSet.of(NEEDS_INPUT, AWAITING_APPROVAL, FAILED);

    public boolean canMoveTo(OrderState to) {
        switch (this) {
            case DETECTED:
                return EnumSet.of(WAITING_HALO_APPROVAL, NEEDS_INPUT, PLANNED, CANCELLED).contains(to);
            case WAITING_HALO_APPROVAL:
                return EnumSet.of(NEEDS_INPUT, PLANNED, CANCELLED).contains(to);
            case NEEDS_INPUT:
                return EnumSet.of(PLANNED, WAITING_HALO_APPROVAL, CANCELLED).contains(to);
            case PLANNED:
                return EnumSet.of(AWAITING_APPROVAL, APPROVED, NEEDS_INPUT, WAITING_HALO_APPROVAL, CANCELLED).contains(to);
            case AWAITING_APPROVAL:
                return EnumSet.of(APPROVED, PLANNED, NEEDS_INPUT, WAITING_HALO_APPROVAL, CANCELLED).contains(to);
            case APPROVED:
                return EnumSet.of(EXECUTING, FAILED).contains(to);
            case EXECUTING:
                return EnumSet.of(DEPLOYED, FAILED).contains(to);
            case DEPLOYED:
                return EnumSet.of(WRITEBACK, FAILED).contains(to);
            case WRITEBACK:
                return EnumSet.of(COMPLETE, FAILED).contains(to);
            case FAILED:
                return EnumSet.of(EXECUTING, ROLLING_BACK).contains(to);
            case ROLLING_BACK:
                return EnumSet.of(ROLLED_BACK, FAILED).contains(to);
            default:
                return false;
        }
    }

    public boolean isTerminal() {
        return TERMINAL.contains(this);
    }

    public boolean isPreApproval() {
        return PRE_APPROVAL.contains(this);
    }

    public String db() {
        return name();
    }
}
