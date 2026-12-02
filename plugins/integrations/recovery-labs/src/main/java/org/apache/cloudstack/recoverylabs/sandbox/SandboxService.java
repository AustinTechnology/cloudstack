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

import java.util.List;

import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabScriptResponse;
import org.apache.cloudstack.recoverylabs.sandbox.api.response.RecoveryLabVlanResponse;

/** What the seven sandbox commands call (DESIGN 12.1 #29-35). */
public interface SandboxService {
    /** Parameters of {@code createRecoveryLabScript} and {@code updateRecoveryLabScript}. */
    class ScriptParams {
        public String name;
        public String description;
        public String body;
        public String interpreter;
        public Integer timeoutSec;
    }

    List<RecoveryLabVlanResponse> listVlans(String id, String state);

    List<RecoveryLabVlanResponse> addVlans(String spec);

    void removeVlans(String spec);

    List<RecoveryLabScriptResponse> listScripts(String id, String name, boolean allVersions);

    RecoveryLabScriptResponse createScript(ScriptParams p);

    /** Writes the next version of the script that {@code id} names. */
    RecoveryLabScriptResponse updateScript(String id, ScriptParams p);

    /** Deletes every version of the script that {@code id} names. */
    void deleteScript(String id);
}
