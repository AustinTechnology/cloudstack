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
package org.apache.cloudstack.voice.pbx;

import java.util.List;

import org.apache.cloudstack.voice.yeastar.YeastarReads;

/** The Yeastar calls the PBX lane makes through one PBX's token session. Writes are separate methods so a dry run can skip them. */
public interface PseApi {
    YeastarReads.SystemInfo systemInformation();

    YeastarReads.Capacity systemCapacity();

    List<YeastarReads.Extension> extensions();

    List<YeastarReads.Trunk> trunks();

    /** {@code id} and {@code name} of the PBX's inbound routes. */
    List<Named> inboundRoutes();

    List<Named> outboundRoutes();

    long createRegisterTrunk(String name, String host, int port, String username, String password, String authName, String codecs);

    long createExtension(String number, String firstName, String lastName, String email, String userPassword, String regPassword);

    long createInboundRoute(String name, long trunkId, List<String> didPatterns, long defaultExtensionId);

    long createOutboundRoute(String name, long trunkId, List<Long> extensionIds);

    class Named {
        public final long id;
        public final String name;

        public Named(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }
}
