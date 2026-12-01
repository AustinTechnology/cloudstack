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
package org.apache.cloudstack.voice.carrier;

import java.util.List;

/** Fields to change on a trunk; a null field is left as it is. Bare IPs become /32 when the form is built. */
public class TrunkChange {
    public String alias;
    public String callerId;
    public List<String> subnets;
    public List<String> ipAuth;
    public List<String> geoipAllow;
    public Boolean cidPrivacy;
    public Boolean cidMask;
    public Boolean disableSipTimers;
    /** 0 clears the limit. */
    public Integer channelLimit;
}
