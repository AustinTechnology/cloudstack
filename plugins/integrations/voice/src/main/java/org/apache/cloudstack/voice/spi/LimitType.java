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
package org.apache.cloudstack.voice.spi;

/** Per-domain limits (DESIGN 5.3). The key is a Domain-scoped ConfigKey; -1 means unlimited. */
public enum LimitType {
    TRUNKS("voice.limit.trunks", "trunks"), DIDS("voice.limit.dids", "numbers"), CHANNELS("voice.limit.channels", "channels"),
    PBXS("voice.limit.pbxs", "PBXs"), PHONES("voice.limit.phones", "deskphones");

    private final String key;
    private final String noun;

    LimitType(String key, String noun) {
        this.key = key;
        this.noun = noun;
    }

    public String key() {
        return key;
    }

    public String noun() {
        return noun;
    }
}
