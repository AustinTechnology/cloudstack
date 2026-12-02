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
package org.apache.cloudstack.storage.sharedfs.smb.core;

/** What the agent reports (DESIGN 9.4); a flavour parses its JSON into this. Fields a lane needs are read from {@link #raw}. */
public class AgentStatus {
    public String health = "unknown";
    public String agentVersion;
    public Long capacityBytes;
    public Long usedBytes;
    /** One of the {@code directory_state} values, or null when the agent did not report it. */
    public String directoryState;
    public String raw;
}
