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

import java.security.GeneralSecurityException;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;

import com.cloud.utils.exception.CloudRuntimeException;

/** Opens the Proxmox client of a target. Tests replace it with scripted fakes that extend {@link PveRest}. */
public interface PveFactory {
    PveRest open(TargetRef target);

    class Default implements PveFactory {
        @Override
        public PveRest open(TargetRef target) {
            Map<String, String> c = target.config;
            if (c.get(TargetConfig.PVE_API) == null || c.get(TargetConfig.PVE_TOKEN_ID) == null || c.get(TargetConfig.PVE_TOKEN_SECRET) == null) {
                throw new CloudRuntimeException("Target " + target.name + " has no Proxmox API address, token id or token secret");
            }
            try {
                return new PveRest(c.get(TargetConfig.PVE_API), c.get(TargetConfig.PVE_TOKEN_ID), c.get(TargetConfig.PVE_TOKEN_SECRET),
                        "true".equals(c.get(TargetConfig.PVE_VALIDATE_SSL)), 30);
            } catch (GeneralSecurityException e) {
                throw new CloudRuntimeException("Cannot create the Proxmox client for " + target.name + ": " + e.getMessage());
            }
        }
    }
}
