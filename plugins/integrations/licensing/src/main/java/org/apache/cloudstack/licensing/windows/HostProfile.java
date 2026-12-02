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
package org.apache.cloudstack.licensing.windows;

import java.time.LocalDate;

/** A dated physical-core profile of one CloudStack host ({@code spla_host}). */
public final class HostProfile {
    public long id;
    public String uuid;
    public long hostId;
    public int sockets;
    public int coresPerSocket;
    public String edition;
    public String note;
    public LocalDate validFrom;
    public LocalDate validTo;

    public int cores() {
        return sockets * coresPerSocket;
    }
}
