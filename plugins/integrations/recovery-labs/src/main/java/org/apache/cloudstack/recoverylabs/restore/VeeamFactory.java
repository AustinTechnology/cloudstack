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

import org.apache.cloudstack.recoverylabs.core.RlConfig;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;

import com.cloud.utils.exception.CloudRuntimeException;

/** Opens the Veeam client of a source. Tests replace it with a scripted fake. */
public interface VeeamFactory {
    VeeamApi open(SourceRef source);

    class Default implements VeeamFactory {
        @Override
        public VeeamApi open(SourceRef source) {
            try {
                return new RestoreVbrClient(source.url, source.username, source.password, source.pveExtId, Boolean.TRUE.equals(RlConfig.VbrValidateSsl.value()), 30);
            } catch (java.security.GeneralSecurityException e) {
                throw new CloudRuntimeException("Cannot create the VBR client for " + source.name + ": " + e.getMessage());
            }
        }
    }
}
