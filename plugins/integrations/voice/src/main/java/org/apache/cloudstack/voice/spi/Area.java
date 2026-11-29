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

/** The seven schema areas and the mode key of each write-capable one. */
public enum Area {
    CORE(null), NUMBERS("voice.numbers.mode"), ORDERING("voice.ordering.mode"), RATING(null), CDR(null), PBX("voice.pbx.mode"), PHONES("voice.phones.mode");

    private final String modeKey;

    Area(String modeKey) {
        this.modeKey = modeKey;
    }

    /** The ConfigKey name holding the area's off/dryrun/live mode, or null when the area never writes to a vendor. */
    public String modeKey() {
        return modeKey;
    }

    public String id() {
        return name().toLowerCase();
    }
}
