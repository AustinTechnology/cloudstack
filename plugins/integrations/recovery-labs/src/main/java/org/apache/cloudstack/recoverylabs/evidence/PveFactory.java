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
package org.apache.cloudstack.recoverylabs.evidence;

import java.security.GeneralSecurityException;
import java.util.Map;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;

/** Opens the Proxmox client of a target from its {@code TargetRef.config} (keys in {@link TargetConfig}); tests replace it. */
public class PveFactory {
    public PveRest open(Map<String, String> config) {
        String api = config.get(TargetConfig.PVE_API);
        String id = config.get(TargetConfig.PVE_TOKEN_ID);
        String secret = config.get(TargetConfig.PVE_TOKEN_SECRET);
        if (StringUtils.isAnyBlank(api, id, secret)) {
            throw new CloudRuntimeException("The target has no Proxmox API URL and lab token configured");
        }
        try {
            return new PveRest(api, id, secret, !"false".equalsIgnoreCase(config.get(TargetConfig.PVE_VALIDATE_SSL)), 30);
        } catch (GeneralSecurityException e) {
            throw new CloudRuntimeException("Cannot build the Proxmox client: " + e.getMessage(), e);
        }
    }
}
