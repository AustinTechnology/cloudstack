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
package org.apache.cloudstack.recoverylabs.sandbox;

import java.security.GeneralSecurityException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.cloudstack.recoverylabs.core.pve.PveRest;
import org.apache.cloudstack.recoverylabs.spi.RlValues.TargetRef;
import org.apache.cloudstack.recoverylabs.spi.TargetConfig;
import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.fasterxml.jackson.databind.JsonNode;

/** Opens a {@link PveApi} for a target from the keys of {@link TargetConfig}. */
public interface PveApiFactory {
    PveApi open(TargetRef target);

    /** The shared Proxmox client of core behind the {@link PveApi} seam, one client per target setting set. */
    class Default implements PveApiFactory {
        private final Map<String, PveApi> clients = new ConcurrentHashMap<>();

        @Override
        public PveApi open(TargetRef target) {
            String url = target.config.get(TargetConfig.PVE_API);
            String tokenId = target.config.get(TargetConfig.PVE_TOKEN_ID);
            String secret = target.config.get(TargetConfig.PVE_TOKEN_SECRET);
            if (StringUtils.isAnyBlank(url, tokenId, secret)) {
                throw new CloudRuntimeException("Target " + target.name + " has no Proxmox API URL, token id and token secret (" + TargetConfig.PVE_API + ", "
                        + TargetConfig.PVE_TOKEN_ID + ", " + TargetConfig.PVE_TOKEN_SECRET + ")");
            }
            boolean validate = Boolean.parseBoolean(StringUtils.defaultIfBlank(target.config.get(TargetConfig.PVE_VALIDATE_SSL), "false"));
            String key = target.id + "|" + url + "|" + tokenId + "|" + validate + "|" + secret.hashCode();
            return clients.computeIfAbsent(key, k -> {
                try {
                    PveRest rest = new PveRest(url, tokenId, secret, validate, 60);
                    return new PveApi() {
                        @Override
                        public JsonNode get(String path, Map<String, String> query) {
                            return rest.get(path, query);
                        }

                        @Override
                        public JsonNode post(String path, Map<String, String> form) {
                            return rest.post(path, form);
                        }

                        @Override
                        public JsonNode put(String path, Map<String, String> form) {
                            return rest.put(path, form);
                        }

                        @Override
                        public JsonNode delete(String path, Map<String, String> query) {
                            return rest.delete(path, query);
                        }
                    };
                } catch (GeneralSecurityException e) {
                    throw new CloudRuntimeException("Cannot create the Proxmox client for " + target.name + ": " + e.getMessage(), e);
                }
            });
        }
    }
}
