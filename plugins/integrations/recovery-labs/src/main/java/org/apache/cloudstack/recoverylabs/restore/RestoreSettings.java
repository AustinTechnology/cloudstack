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
package org.apache.cloudstack.recoverylabs.restore;

/** The settings the drivers read, behind an interface so a driver is unit-tested without the configuration framework. */
public interface RestoreSettings {
    /** {@link RestoreConfig#DRIVER_IR} or {@link RestoreConfig#DRIVER_NEWVM}. */
    String driverKey();

    boolean labCloneEnabled();

    boolean ccRecoveryEnabled();

    int restoreTimeoutMinutes();

    /** Reads the ConfigKeys; an unreadable key (no configuration depot, as in a unit test) gives its default. */
    class FromConfig implements RestoreSettings {
        @Override
        public String driverKey() {
            String v = RestoreConfig.Driver.value();
            return RestoreConfig.DRIVER_NEWVM.equalsIgnoreCase(v == null ? "" : v.trim()) ? RestoreConfig.DRIVER_NEWVM : RestoreConfig.DRIVER_IR;
        }

        @Override
        public boolean labCloneEnabled() {
            return Boolean.TRUE.equals(RestoreConfig.LabCloneEnabled.value());
        }

        @Override
        public boolean ccRecoveryEnabled() {
            return Boolean.TRUE.equals(RestoreConfig.CcRecoveryEnabled.value());
        }

        @Override
        public int restoreTimeoutMinutes() {
            Integer v = RestoreConfig.RestoreTimeoutMinutes.value();
            return v == null || v < 1 ? 30 : v;
        }
    }
}
