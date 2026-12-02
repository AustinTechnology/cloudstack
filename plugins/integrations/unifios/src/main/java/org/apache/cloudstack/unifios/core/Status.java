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

/** The user-visible status of a controller (DESIGN 4.5). The label is stored in {@code uos_controller.status}. */
public enum Status {
    DELETING("Deleting"), STOPPED("Stopped"), ERROR("Error"), CREATING("Creating"), UPDATING("Updating"), STARTING("Starting"),
    SETUP_REQUIRED("Setup required"), DEGRADED("Degraded"), RUNNING("Running");

    private final String label;

    Status(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Status fromLabel(String s) {
        for (Status v : values()) {
            if (v.label.equals(s)) {
                return v;
            }
        }
        return null;
    }

    /** Statuses that may raise alert 124 when entered (Degraded and Error). */
    public boolean isFault() {
        return this == DEGRADED || this == ERROR;
    }
}
